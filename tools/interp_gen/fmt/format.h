// Just enough of fmt::format for the PS2Recomp translators: "{}", "{:X}", "{:08X}", "{{", "}}".
#pragma once
#include <iomanip>
#include <sstream>
#include <string>

namespace fmt
{
    template <class T>
    std::string hlArg(const std::string &spec, const T &v)
    {
        std::ostringstream o;
        if (spec.find('X') != std::string::npos)
            o << std::uppercase << std::hex;
        if (spec.size() > 2 && spec[1] == '0')
            o << std::setfill('0') << std::setw(spec[2] - '0');
        if constexpr (sizeof(T) == 1)
            o << static_cast<int>(v);
        else
            o << v;
        return o.str();
    }

    template <class... A>
    std::string format(const std::string &f, const A &...args)
    {
        auto pick = [&](size_t n, const std::string &spec) {
            std::string out;
            size_t i = 0;
            ((i++ == n ? void(out = hlArg(spec, args)) : void()), ...);
            return out;
        };
        std::string out;
        size_t n = 0;
        for (size_t i = 0; i < f.size(); ++i)
        {
            if ((f[i] == '{' || f[i] == '}') && i + 1 < f.size() && f[i + 1] == f[i])
                out += f[i++];
            else if (f[i] == '{')
            {
                const size_t end = f.find('}', i);
                out += pick(n++, f.substr(i + 1, end - i - 1));
                i = end;
            }
            else
                out += f[i];
        }
        return out;
    }
}
