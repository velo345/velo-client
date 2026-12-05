#!/usr/bin/env python3
"""Builds src/client/resources/assets/velo-client/lyrics/pinyin.bin from the Unicode Unihan database (kMandarin =
the most customary Mandarin reading), for the Lyrics romanizer (Romanizer.java).

Usage: python3 make_pinyin.py <path to Unihan_Readings.txt> <out pinyin.bin>
(Unihan.zip: https://www.unicode.org/Public/UCD/latest/ucd/Unihan.zip - Unicode License v3.)

Format: u16 syllable count, the syllables as ASCII joined by '\n' (u16 byte length first), then one u16 per code point
U+4E00..U+9FFF: 0 = no reading, n = syllables[n - 1]. Tones are dropped, u-umlaut becomes plain "u".
"""
import struct, sys, unicodedata

FIRST, LAST = 0x4E00, 0x9FFF
# readings kMandarin gets "wrong" for song lyrics (it lists the dictionary reading, songs mostly use these)
OVERRIDES = {'的': 'de', '了': 'le', '着': 'zhe', '么': 'me', '们': 'men', '个': 'ge', '吗': 'ma', '呢': 'ne', '吧': 'ba',
             '啊': 'a', '得': 'de', '地': 'di', '子': 'zi', '么': 'me', '著': 'zhe', '麼': 'me', '嗎': 'ma', '們': 'men',
             '個': 'ge', '還': 'hai', '还': 'hai', '都': 'dou', '和': 'he', '为': 'wei', '為': 'wei', '只': 'zhi', '会': 'hui',
             '會': 'hui', '说': 'shuo', '說': 'shuo', '长': 'chang', '長': 'chang', '觉': 'jue', '覺': 'jue', '乐': 'le',
             '樂': 'le', '重': 'zhong', '行': 'xing', '要': 'yao', '看': 'kan', '一': 'yi', '不': 'bu', '那': 'na', '哪': 'na',
             '没': 'mei', '沒': 'mei', '谁': 'shei', '誰': 'shei', '这': 'zhe', '這': 'zhe', '似': 'si', '落': 'luo', '得': 'de'}


def plain(p):
    p = p.replace('ü', 'v').replace('Ü', 'v')
    p = ''.join(c for c in unicodedata.normalize('NFD', p) if not unicodedata.combining(c))
    return p.replace('v', 'u').lower()


def main(src, out):
    reading = {}
    with open(src, encoding='utf-8') as f:
        for line in f:
            if '\tkMandarin\t' not in line:
                continue
            cp, _, val = line.rstrip('\n').split('\t')
            c = int(cp[2:], 16)
            if FIRST <= c <= LAST:
                reading[c] = plain(val.split()[0])
    for ch, p in OVERRIDES.items():
        reading[ord(ch)] = p
    sylls = sorted(set(reading.values()))
    index = {s: i + 1 for i, s in enumerate(sylls)}
    names = '\n'.join(sylls).encode('ascii')
    with open(out, 'wb') as f:
        f.write(struct.pack('>HH', len(sylls), len(names)))
        f.write(names)
        f.write(b''.join(struct.pack('>H', index.get(reading.get(c), 0)) for c in range(FIRST, LAST + 1)))
    print(len(reading), 'characters,', len(sylls), 'syllables')


if __name__ == '__main__':
    main(sys.argv[1], sys.argv[2])
