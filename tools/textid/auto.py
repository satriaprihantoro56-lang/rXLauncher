#!/usr/bin/env python3
"""Machine-translates every string id.tsv does not cover yet (Google Translate, unofficial endpoint), into auto.tsv,
then rebuilds hl_text_id.h. Safe to stop and run again: finished strings are kept.
Usage: python3 tools/textid/auto.py /path/to/TEXTENG.BIN"""
import json, os, re, subprocess, sys, time, urllib.parse, urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
MANUAL, AUTO = os.path.join(HERE, 'id.tsv'), os.path.join(HERE, 'auto.tsv')
HEADER = os.path.join(HERE, '../../recomp/android/host/hl_text_id.h')
# Game words the translator must leave alone (held as placeholders, like the tags).
KEEP = {'Hidden Leaf Village': 'Desa Konoha', 'Hidden Sand Village': 'Desa Suna', 'Hidden Leaf': 'Konoha',
        'Hidden Sand': 'Suna', 'Ultimate Jutsu': None, 'Substitution Jutsu': 'Jurus Pengganti', 'Ninjutsu': None,
        'Taijutsu': None, 'Genjutsu': None, 'Jutsu': None, 'Chakra': None, 'Shuriken': None, 'Kunai': None,
        'Rasengan': None, 'Chidori': None, 'Sharingan': None, 'Hokage': None, 'Kazekage': None, 'Akatsuki': None,
        'Genin': None, 'Chunin': None, 'Jonin': None, 'Anbu': None, 'ryo': None, 'Might Guy': None, 'Guy': None,
        'Rock Lee': None, 'Lee': None, 'Sai': None}
TAG = re.compile(r'<icon\w+>|<color\w+>|<WHITE>|<BLACK>|<br>|%\d|@|\r|\n|\b(?:' +
                 '|'.join(sorted(map(re.escape, KEEP), key=len, reverse=True)) + r')\b')
# Stiff machine Indonesian -> the way people talk.
CASUAL = [(r'\bApakah (?:Anda|kamu) (?:ingin|mau)\b', 'Mau'), (r'\bApakah\s+(\w)', None), (r'\bAnda\b', 'kamu'),
          (r'\bSilakan\b', 'Ayo'), (r'\bdapat (?=me|di|ber)', 'bisa '), (r'\bingin\b', 'mau'), (r'\bhendak\b', 'mau'),
          (r'\bMari kita\b', 'Ayo'), (r'\bmari kita\b', 'ayo'), (r'\btelah\b', 'sudah'), (r'\bmengapa\b', 'kenapa'),
          (r'\bMengapa\b', 'Kenapa'), (r'\btidak bisa\b', 'nggak bisa'), (r'\bhanya\b', 'cuma'), (r'\bsangat\b', 'banget')]


def casual(text):
    for pattern, new in CASUAL:
        if new is None:  # drop a leading "Apakah" and capitalise what follows
            text = re.sub(pattern, lambda m: m.group(1).upper(), text)
        else:
            text = re.sub(pattern, new, text)
    text = re.sub(r'\b(\w+) banget\b', r'\1 banget', re.sub(r'\bbanget (\w+)', r'\1 banget', text))
    return text
SHORT = [('dengan', 'dgn'), ('untuk', 'utk'), ('yang', 'yg'), ('tidak', 'tak'), ('karena', 'krn'),
         ('sudah', 'sdh'), ('kepada', 'ke'), ('Anda', 'kau'), ('kamu', 'kau'), ('adalah', '')]


def strings(data):
    """(offset, text, room) of every English sentence or name after the character-name table."""
    for m in re.finditer(rb'(?<=\x00)([\x20-\x7e\xa0-\xff\r\n]{2,})(?=\x00)', data):
        o, s = m.start(1), m.group(1)
        text = s.decode('latin1')
        if o < 0x6e0 or not re.search(r'[a-z]{2}', text) or re.match(r'^(Test|[a-z]+\d*$)', text):
            continue
        end = (o + len(s) + 8) // 8 * 8
        yield o, text, end - o - 1 if not any(data[o + len(s):end]) else len(s)


def google(text):
    q = urllib.parse.urlencode({'client': 'gtx', 'sl': 'en', 'tl': 'id', 'dt': 't', 'q': text}).encode()  # POST
    for wait in (5, 15, 45, 90, 0):
        try:
            with urllib.request.urlopen('https://translate.googleapis.com/translate_a/single', data=q, timeout=30) as r:
                return ''.join(p[0] for p in json.load(r)[0] if p[0])
        except Exception as e:
            if not wait:
                raise ConnectionError(f'Google menolak/gagal: {e}')
            time.sleep(wait)


def translate(text, room, engine=google):
    tags = TAG.findall(text)
    put = [KEEP.get(t) or t for t in tags]
    n = iter(range(len(tags)))
    out = casual(engine(TAG.sub(lambda _: '{%d}' % next(n), text)))
    if sorted(re.findall(r'\{(\d+)\}', out)) == sorted(map(str, range(len(tags)))):
        out = re.sub(r'\{(\d+)\}', lambda m: put[int(m.group(1))], out)
    else:  # the placeholders got mangled: translate the pieces between the tags
        parts = TAG.split(text)
        done = [casual(engine(p)) if re.search(r'[A-Za-z]{2}', p) else p for p in parts]
        done = [(' ' if a[:1] == ' ' else '') + b.strip() + (' ' if a[-1:] == ' ' else '') for a, b in zip(parts, done)]
        out = ''.join(x + y for x, y in zip(done, put + ['']))
    for a, b in (('\u2018', "'"), ('\u2019', "'"), ('\u201c', '"'), ('\u201d', '"'), ('\u2026', '...'), ('\t', ' ')):
        out = out.replace(a, b)
    out = out.encode('latin1', 'ignore').decode('latin1')
    for a, b in SHORT:  # abbreviate only as far as needed to fit the original space
        if len(out) <= room:
            break
        out = re.sub(r'\b%s\b' % a, b, out).replace('  ', ' ')
    return out if len(out) <= room else None


def batches(todo, limit=2500):
    batch, size = [], 0
    for t in todo:
        if batch and size + len(t[1]) > limit:
            yield batch
            batch, size = [], 0
        batch.append(t)
        size += len(t[1]) + 1
    if batch:
        yield batch


def translate_batch(batch, engine, pause):
    """One request with one string per line. A line whose placeholders do not come back right is redone alone."""
    masked = []
    for _, text, _ in batch:
        n = iter(range(len(text)))
        masked.append(TAG.sub(lambda _: '{%d}' % next(n), text))
    lines = engine('\n'.join(masked)).split('\n')
    if len(lines) != len(batch):
        lines = [None] * len(batch)
    out = []
    for (_, text, room), line in zip(batch, lines):
        tags = TAG.findall(text)
        if line is not None and sorted(re.findall(r'\{(\d+)\}', line)) == sorted(map(str, range(len(tags)))):
            out.append(translate(text, room, lambda _, line=line: line.strip()))
        else:
            time.sleep(pause)
            out.append(translate(text, room, engine))
    return out


def keys(path):
    if not os.path.exists(path):
        return set()
    return {int(l.split('\t')[0], 16) for l in open(path, encoding='utf-8') if '\t' in l}


def main(binary, engine=google, pause=1.0):
    data = open(binary, 'rb').read()
    have = keys(MANUAL) | keys(AUTO)
    todo = [t for t in strings(data) if t[0] not in have]
    print(len(todo), 'teks akan diterjemahkan')
    long = 0
    with open(AUTO, 'a', encoding='utf-8') as f:
        start, done = time.time(), 0
        for batch in batches(todo):
            if time.time() - start > 25 * 60:  # finish before the CI step is killed, so the header gets built
                print(f'::warning::Waktu habis di {done}/{len(todo)}, jalankan build lagi.')
                break
            try:
                outs = translate_batch(batch, engine, pause)
            except ConnectionError as e:  # keep what is done; the next run carries on from here
                print(f'::warning::{e}. Berhenti di {done}/{len(todo)}, jalankan build lagi.')
                break
            for (o, text, room), out in zip(batch, outs):
                if out is None:
                    long += 1
                elif out != text:
                    f.write('%x\t%s\n' % (o, out.replace('\r', '\\r').replace('\n', '\\n')))
            f.flush()
            done += len(batch)
            print(f'{done}/{len(todo)}', flush=True)
            time.sleep(pause)
    print(long, 'teks tetap Inggris karena terjemahannya tidak muat')
    subprocess.run([sys.executable, os.path.join(HERE, 'make.py'), binary, MANUAL, HEADER], check=True)


if __name__ == '__main__':
    main(sys.argv[1])
