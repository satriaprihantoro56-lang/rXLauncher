#!/usr/bin/env python3
"""Generate hlgs_rr_compat.cpp for embedded libnsun5port.so builds.

When HL_GSOWN_EMBEDDED=ON and HL_GSOWN_RR_DILIGENT=ON:
- ps2_runtime compiles ran-j/PS2Recomp's gs_cpu_backend.cpp.
- hlgs_rr / ps2_gs_gpu compile Rumble-Racing-Android's gs_diligent_backend.cpp
  and gs_diligent_device.cpp (which includes gs_hw_backend.inl).

Two symbols referenced by Rumble-Racing's Diligent GS code do not exist in
PS2Recomp's gs_cpu_backend.cpp:
  1. gsTexCount(const GSPrimitiveBatch&, unsigned int)
  2. GSCpuBackend::RecordExternalLocalTransfer(const GSTransferCommand&)

This script inspects rr-engine's headers and gs_cpu_backend.cpp at configure
time to emit matching definitions without touching PS2Recomp's object layout
(avoiding ODR/memory-corruption crashes and keeping ccache valid for all 706
unity build translation units).
"""

import pathlib
import re
import sys


def read_text(path: pathlib.Path) -> str:
    return path.read_text(encoding="utf-8", errors="replace")


def clean_return_type(raw: str) -> str:
    raw = re.sub(r"\b(public|private|protected)\s*:", "", raw)
    raw = re.sub(r"\b(virtual|static|inline|extern)\b", "", raw)
    return " ".join(raw.split()).strip()


def find_matching_brace(text: str, open_idx: int) -> int:
    depth = 0
    in_str = None
    in_line_comment = False
    in_block_comment = False
    i = open_idx
    n = len(text)
    while i < n:
        ch = text[i]
        nxt = text[i + 1] if i + 1 < n else ""
        if in_line_comment:
            if ch == "\n":
                in_line_comment = False
        elif in_block_comment:
            if ch == "*" and nxt == "/":
                in_block_comment = False
                i += 1
        elif in_str is not None:
            if ch == "\\":
                i += 1
            elif ch == in_str:
                in_str = None
        else:
            if ch == "/" and nxt == "/":
                in_line_comment = True
                i += 1
            elif ch == "/" and nxt == "*":
                in_block_comment = True
                i += 1
            elif ch in ('"', "'"):
                in_str = ch
            elif ch == "{":
                depth += 1
            elif ch == "}":
                depth -= 1
                if depth == 0:
                    return i
        i += 1
    return -1


def find_texcount_decl(include_dir: pathlib.Path):
    pattern = re.compile(
        r"(?m)^[ \t]*([A-Za-z_][\w:<> \t\*&]*?)[ \t]+gsTexCount[ \t]*\([^;{}]*\)[ \t]*;"
    )
    for h in sorted(include_dir.glob("*.h")):
        txt = read_text(h)
        m = pattern.search(txt)
        if m:
            ret = clean_return_type(m.group(1))
            return h.name, ret, m.group(0).strip()
    return None, "uint32_t", None


def find_record_transfer_decl(include_dir: pathlib.Path):
    pattern = re.compile(
        r"(?m)^[ \t]*([A-Za-z_][\w:<> \t\*&]*?)[ \t]+RecordExternalLocalTransfer[ \t]*\([^;{}]*\)[ \t]*;"
    )
    for h in sorted(include_dir.glob("*.h")):
        txt = read_text(h)
        m = pattern.search(txt)
        if m:
            ret = clean_return_type(m.group(1))
            return h.name, ret, m.group(0).strip()
    return None, "void", None


def find_texcount_def(src_dir: pathlib.Path):
    pattern = re.compile(
        r"(?m)^[ \t]*([A-Za-z_][\w:<> \t\*&]*?)[ \t]+gsTexCount[ \t]*\(([^)]*)\)[ \t]*\{"
    )
    candidates = []
    primary = src_dir / "gs_cpu_backend.cpp"
    if primary.exists():
        candidates.append(primary)
    for cpp in sorted(src_dir.glob("*.cpp")):
        if cpp == primary:
            continue
        if "diligent" in cpp.name.lower():
            continue
        candidates.append(cpp)

    for cpp in candidates:
        txt = read_text(cpp)
        m = pattern.search(txt)
        if not m:
            continue
        brace_open = m.end() - 1
        brace_close = find_matching_brace(txt, brace_open)
        if brace_close == -1:
            continue
        body = txt[brace_open : brace_close + 1]
        ret = clean_return_type(m.group(1))
        params = m.group(2).strip()
        # Verify the extracted body is self-contained (doesn't call unknown
        # internal static helpers defined only inside gs_cpu_backend.cpp).
        calls = set(re.findall(r"\b([A-Za-z_]\w*)\s*\(", body))
        allowed = {
            "if",
            "else",
            "for",
            "while",
            "switch",
            "return",
            "sizeof",
            "static_cast",
            "const_cast",
            "reinterpret_cast",
            "min",
            "max",
            "clamp",
            "abs",
            "std",
            "assert",
            "gsTexCount",
        }
        unknown_calls = {c for c in calls if c not in allowed and not c.startswith("GS_")}
        method_calls = set(re.findall(r"(?:\.|->)\s*([A-Za-z_]\w*)\s*\(", body))
        std_calls = set(re.findall(r"std::([A-Za-z_]\w*)\s*\(", body))
        free_unknown = unknown_calls - method_calls - std_calls
        if not free_unknown:
            return cpp.name, ret, params, body
        print(
            f"[gen_rr_compat] gsTexCount body in {cpp.name} references "
            f"external helpers {sorted(free_unknown)}; using safe fallback"
        )
    return None, None, None, None


def default_return_stmt(ret_type: str) -> str:
    clean = ret_type.replace("const", "").strip()
    if clean == "void":
        return ""
    if clean == "bool":
        return "return false;"
    return "return {};"


def main() -> int:
    if len(sys.argv) not in (3, 4) or (len(sys.argv) == 4 and sys.argv[3] != "--texcount-only"):
        print("Usage: gen_rr_compat.py <rr-engine/ps2xRuntime> <out.cpp> [--texcount-only]", file=sys.stderr)
        return 2

    rr_engine = pathlib.Path(sys.argv[1])
    out_cpp = pathlib.Path(sys.argv[2])
    texcount_only = len(sys.argv) == 4 and sys.argv[3] == "--texcount-only"
    inc_dir = rr_engine / "include" / "runtime" / "gs"
    src_dir = rr_engine / "src" / "lib" / "gs"

    tc_hdr, tc_ret, tc_decl = find_texcount_decl(inc_dir)
    rt_hdr, rt_ret, rt_decl = find_record_transfer_decl(inc_dir)
    def_file, def_ret, def_params, def_body = find_texcount_def(src_dir)

    lines = [
        "// Auto-generated by recomp/android/gsown/gen_rr_compat.py",
        "// Provides Rumble-Racing Diligent GS symbols missing from PS2Recomp's gs_cpu_backend.cpp.",
        "#include <algorithm>",
        "#include <cstdint>",
        "#include <cstddef>",
        '#include "runtime/gs/gs_backend.h"',
        '#include "runtime/gs/gs_cpu_backend.h"',
    ]
    if tc_hdr and tc_hdr not in ("gs_backend.h", "gs_cpu_backend.h"):
        lines.append(f'#include "runtime/gs/{tc_hdr}"')
    if rt_hdr and rt_hdr not in ("gs_backend.h", "gs_cpu_backend.h", tc_hdr):
        lines.append(f'#include "runtime/gs/{rt_hdr}"')

    lines.append("")
    if def_body is not None:
        lines.append(f"// Extracted verbatim from {def_file}")
        lines.append(f"{def_ret} gsTexCount({def_params})")
        lines.append(def_body)
        print(f"[gen_rr_compat] Extracted gsTexCount from {def_file} ({def_ret})")
    else:
        ret_stmt = default_return_stmt(tc_ret)
        lines.append(f"// Safe fallback (decl: {tc_decl or 'unknown'})")
        lines.append(f"{tc_ret} gsTexCount(const GSPrimitiveBatch &, unsigned int) {{ {ret_stmt} }}")
        print(f"[gen_rr_compat] Using fallback gsTexCount ({tc_ret})")

    if not texcount_only:
        lines.append("")
        rt_stmt = default_return_stmt(rt_ret)
        lines.append(
            "// Safe no-op to avoid touching GSCpuBackend fields across PS2Recomp vs rr-engine layouts."
        )
        lines.append(f"// (decl: {rt_decl or 'unknown'})")
        lines.append(
            f"{rt_ret} GSCpuBackend::RecordExternalLocalTransfer(const GSTransferCommand &) {{ {rt_stmt} }}"
        )
        lines.append("")

    out_cpp.parent.mkdir(parents=True, exist_ok=True)
    out_cpp.write_text("\n".join(lines), encoding="utf-8")
    print(f"[gen_rr_compat] Wrote {out_cpp} (RecordExternalLocalTransfer -> {rt_ret})")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
