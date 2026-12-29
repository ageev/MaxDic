#!/usr/bin/env python3
"""Build a MaxDic database from a finished dictionary folder.

usage: build_db.py PAIR_DIR OUT_DIR [--check 200] [--built 2026-12-27.2]

Needs two packages: pip install wordfreq snowballstemmer

PAIR_DIR is named <anything>-<source>-<target> and holds build_full.py, the lexicon and the translations.
The articles come from the functions of that build_full.py, so the text equals the e-reader edition.
Nothing inside PAIR_DIR is changed.

entry.freq is the Zipf frequency of the lemma from wordfreq times 100, 0 if unknown.

The reverse table finds entries by their translations. The app has to prepare what is typed with the same steps,
see reverse_key(): lower case, words are runs of letters and digits with inner hyphens, joined by one space.
Russian also has yo as ye, and each word goes through the Snowball Russian stemmer. Turkish and Polish words are
not stemmed. Turkish lower case turns I into dotless i and dotted I into i.
A key is a whole translation of up to 4 words or one content word of a longer translation.
A lower rank is a better answer, see rank().
"""
import argparse
import contextlib
import datetime
import functools
import glob
import html
import importlib.util
import json
import os
import random
import re
import sqlite3
import sys
import unicodedata

import snowballstemmer
import wordfreq

APPLICATION_ID = 0x4D584443  # "MXDC"
USER_VERSION = 1
SAMPLES = ("Haus", "hob", "Träumen", "Ungeziefer", "ungeheueren", "aufstehen", "See", "Bank")

SCHEMA = """
CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT);
CREATE TABLE entry(
    id INTEGER PRIMARY KEY,
    lemma TEXT NOT NULL,
    pos TEXT NOT NULL,
    gender TEXT,
    plural TEXT,
    verb_forms TEXT,
    ipa TEXT,
    note TEXT,
    senses TEXT NOT NULL,
    freq INTEGER NOT NULL
);
CREATE TABLE form(key TEXT NOT NULL, entry INTEGER NOT NULL, PRIMARY KEY(key, entry)) WITHOUT ROWID;
CREATE TABLE reverse(
    key TEXT NOT NULL, rank INTEGER NOT NULL, entry INTEGER NOT NULL, PRIMARY KEY(key, rank, entry)
) WITHOUT ROWID;
"""

MAX_PHRASE = 4  # words in a key
MAX_ANSWERS = 80  # entries per key
WORD = re.compile(r"[^\W_]+(?:-[^\W_]+)*")
BRACKETS = re.compile(r"\([^()]*\)")
FUNCTION_WORDS = {
    "ru": "а без бы в во вы для до его ее если же за и из или им их к как ко кто ли либо мы на над не нет ни но о об он она "
    "они оно от перед по под при про с свой себе себя со так то тот ты у что чтобы это этот я",
    "pl": "a aby albo ale bez by być co coś czy dla do go i ich jak jako jego jej jest już ktoś ku lub ma na nad nie o "
    "od oraz po pod przed przez przy się są ta tak te ten to tym u w we z za ze że żeby",
    "tr": "ama bir biri birini bu çok da daha de değil diye en gibi her için ile ise kadar ki mi mı mu mü o olan olarak "
    "olma şey şu üzere ve veya ya",
}
FUNCTION_WORDS = {language: set(words.split()) for language, words in FUNCTION_WORDS.items()}
LETTERS = {"ru": "[а-я]"}
ANY_LETTER = r"[^\W\d_]"
GERMAN_ARTICLES = {"м.": "der", "ж.": "die", "ср.": "das", "м./ж.": "der/die"}

# Letters that were damaged in the stored translations.
REPAIRS = {
    "ножев\ufffd\ufffdя": "ножевая",
    "райте\ufffd\ufffd": "райтер",
    "субстантивный, субстантивн\ufffd\ufffdй": "субстантивный",
    "цинд\ufffd\ufffdнический": "циндинический",
    "психос\ufffd\ufffdазия": "психостазия",
    "полне\ufffd\ufffdь": "полнеть",
    "пассерinа": "пассерина",
    "боксiт": "боксит",
}
# Latin vowels with a stress mark inside Russian words.
STRESSED = str.maketrans("áéóúýÁÉÓÚÝ", "аеоууАЕОУУ")
STRESSED_WORD = re.compile(r"\w*(?:[а-яё][áéóúý]|[áéóúý][а-яё])\w*", re.I)


def normalize(text):
    """The app uses the same steps for the selected word. Keep both in sync."""
    return unicodedata.normalize("NFC", text).replace("\u2019", "'").lower()


def keys(word, source):
    key = normalize(word)
    found = {key}
    if source == "de" and "ß" in key:
        found.add(key.replace("ß", "ss"))
    return found


def repair(text):
    for damaged, right in REPAIRS.items():
        text = text.replace(damaged, right)
    return STRESSED_WORD.sub(lambda match: match[0].translate(STRESSED), text)


@functools.cache
def stem(word, stemmer=snowballstemmer.stemmer("russian")):
    return stemmer.stemWord(word)


def words(text, target="ru"):
    """The app splits what is typed in the same way. Keep both in sync."""
    text = unicodedata.normalize("NFC", text)
    if target == "tr":
        text = text.replace("İ", "i").replace("I", "ı")
    text = text.lower()
    return WORD.findall(text.replace("ё", "е") if target == "ru" else text)


def join(tokens, target):
    return " ".join(map(stem, tokens) if target == "ru" else tokens)


def reverse_key(text, target):
    return join(words(text, target), target)


def variants(part, target):
    """Polish verbs come as aspect pairs: "pisać / napisać". Each of them is a translation of its own."""
    return part.split(" / ") if target == "pl" else [part]


def frequency(lemma, language):
    return round(wordfreq.zipf_frequency(lemma, language) * 100)


def split_translations(sense):
    """Split at commas and semicolons outside brackets."""
    depth, part = 0, ""
    for char in sense:
        depth += (char == "(") - (char == ")")
        if char in ",;" and depth <= 0:
            yield part
            part = ""
        else:
            part += char
    yield part


def rank(freq, sense, position, labelled, qualified, inside, block):
    """Lower is better. One step of the Zipf scale weighs as much as RARITY / SENSE senses."""
    return (
        max(0, 700 - freq) * RARITY // 100
        + min(sense, 10) * SENSE
        + min(position, 10) * POSITION
        + labelled * LABELLED
        + qualified * QUALIFIED
        + inside * INSIDE
        + min(block, 3) * BLOCK
    )


RARITY = 20
SENSE = 12
POSITION = 8
LABELLED = 30  # "(устар.) ...", "(разг.) ..."
QUALIFIED = 25  # "идти (о дожде)" is not simply "идти"
INSIDE = 1000  # one word of a longer translation
BLOCK = 30  # a later part of speech of the headword, English only: "in" is "at home" as an adjective, "house" is a better answer


def reverse_keys(senses, freq, target, block=0):
    """{key: best rank} for one entry."""
    letter = LETTERS.get(target, ANY_LETTER)
    found = {}
    for number, sense in enumerate(senses):
        labelled = sense.startswith("(")
        for position, part in enumerate(split_translations(sense)):
            qualified = bool(re.search(r"\w.*\(", BRACKETS.sub("(", part)))
            for variant in variants(BRACKETS.sub(" ", part), target):
                tokens = words(variant, target)
                if not re.search(letter, " ".join(tokens)):
                    continue
                keys_here = []
                if len(tokens) <= MAX_PHRASE:
                    keys_here.append((join(tokens, target), False))
                if len(tokens) > 1:
                    keys_here += [
                        (join([token], target), True)
                        for token in tokens
                        if token not in FUNCTION_WORDS[target] and re.search(letter + "{2}", token)
                    ]
                for key, inside in keys_here:
                    value = rank(freq, number, position, labelled, qualified, inside, block)
                    found[key] = min(value, found.get(key, value))
    return found


def load_builder(pair_dir):
    path = os.path.join(pair_dir, "build_full.py")
    spec = importlib.util.spec_from_file_location("build_full", path)
    module = importlib.util.module_from_spec(spec)
    sys.dont_write_bytecode = True
    spec.loader.exec_module(module)
    return module


def first_existing(pair_dir, names):
    for name in names:
        path = os.path.join(pair_dir, name)
        if os.path.exists(path):
            return path
    sys.exit(f"none of these exist in {pair_dir}: {', '.join(names)}")


def read_json(path):
    with open(path, encoding="utf-8") as f:
        return json.load(f)


def load_translations(folder, builder):
    """The same merge as main() of build_full.py: register labels from the second pass replace the senses."""
    relabel = getattr(builder, "maths_back", lambda old, new: new)  # keeps the label for mathematics, English-Russian only
    found = {}
    for path in sorted(glob.glob(os.path.join(folder, "cache", "*.json"))):
        for row in read_json(path):
            found[(row["lemma"], row["pos"])] = row
    for path in sorted(glob.glob(os.path.join(folder, "rude", "cache", "*.json"))):
        for row in read_json(path):
            key = (row["lemma"], row["pos"])
            if key in found and row.get("ru"):
                found[key] = dict(found[key], ru=relabel(found[key]["ru"], row["ru"]))
    return found


def load_articles(builder, lexicon, translations, meta):
    """(lexicon entry, translation) pairs in article order."""
    main_uses = builder.main.__code__.co_names + builder.main.__code__.co_consts
    fixes = getattr(builder, "FIXES", {}) if "__all__" in main_uses else {}
    groups = {}
    with open(lexicon, encoding="utf-8") as f:
        for line in f:
            entry = json.loads(line)
            if meta["source"] == "de" and meta["target"] != "ru":  # a few words came with Russian marks
                entry["gender"] = GERMAN_ARTICLES.get(entry.get("gender"), entry.get("gender"))
            translation = translations.get((entry["lemma"], entry["pos"]))
            if translation and not translation.get("ru") and "__all__" in fixes.get(f"{entry['lemma']}|{entry['pos']}", {}):
                translation = dict(translation, ru=["-"])  # clean_ru() takes the senses from fixes.json
            if translation and translation.get("ru"):
                groups.setdefault(entry["lemma"], []).append((entry, translation))
    order = {pos: i for i, pos in enumerate(builder.POS_ORDER)}
    for lemma in sorted(groups, key=lambda w: (w.lower(), w)):
        # English keeps the order of Wiktionary, as in the e-reader edition: go is a verb first, cat is a noun first.
        if meta["source"] != "en":
            groups[lemma].sort(key=lambda pair: order.get(pair[0]["pos"], 99))
        elif "isupper" in main_uses and len(lemma) > 1 and lemma.isupper():  # FBI: the plain sense before the joke
            groups[lemma].sort(key=lambda pair: starts_with_label(builder, *pair))
        yield from groups[lemma]


def clean(builder, entry, translation):
    args = [entry["lemma"], translation.get("ru", [])]
    if builder.clean_ru.__code__.co_argcount > 2:
        args.append(entry["pos"])
    return builder.clean_ru(*args)


def starts_with_label(builder, entry, translation):
    return (clean(builder, entry, translation) or ["("])[0].startswith("(")


def senses_and_note(builder, entry, translation):
    senses = [repair(" ".join(builder.dash(sense).split())) for sense in clean(builder, entry, translation)]
    note = translation.get("note", "").strip()
    if "fix_note" in builder.block.__code__.co_names:  # the English editions do not use it
        note = builder.fix_note(entry, note)
    note = repair(builder.dash(builder.fix_words(note)))
    return [sense for sense in senses if sense], note


def attribution(builder_path):
    with open(builder_path, encoding="utf-8") as f:
        source = f.read()
    match = re.search(r"<small>(Daten: .*?|Data: .*?|Datos: .*?|Données.*?: .*?|Dati: .*?)</small>", source)
    if not match:
        sys.exit("no attribution line found in build_full.py")
    line = match.group(1).lower()
    if "wiktionary" not in line:
        sys.exit("the attribution line does not name Wiktionary")
    sites = sorted(set(re.findall(r"\b[a-z]{2}\.wiktionary\.org", match.group(1))))
    where = f" ({', '.join(sites)})" if sites else ""
    return f"Based on data from Wiktionary{where} and its contributors" + (
        ", extracted with Wiktextract (Kaikki.org)." if "wiktextract" in line and "kaikki.org" in line else "."
    ) + " Word frequencies from wordfreq by Robyn Speer."


def write_database(path, articles, builder, meta):
    source = meta["source"]
    kept = []
    with contextlib.closing(sqlite3.connect(path)) as db:
        db.execute("PRAGMA page_size = 4096")
        db.execute("PRAGMA journal_mode = DELETE")
        db.execute(f"PRAGMA application_id = {APPLICATION_ID}")
        db.execute(f"PRAGMA user_version = {USER_VERSION}")
        db.executescript(SCHEMA)
        forms = set()
        answers = {}
        blocks = {}  # headword: entries so far
        for entry, translation in articles:
            senses, note = senses_and_note(builder, entry, translation)
            if not senses:
                continue
            number = len(kept) + 1
            freq = frequency(entry["lemma"], source)
            grammar = entry.get("verb_forms") or entry.get("comparative")
            optional = [entry.get("gender") or None, entry.get("plural") or None, grammar or None, entry.get("ipa") or None]
            db.execute(
                "INSERT INTO entry VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                (number, entry["lemma"], entry["pos"], *optional, note or None, "\n".join(senses), freq),
            )
            block = blocks.get(entry["lemma"], 0) if source == "en" else 0  # only English keeps the order of Wiktionary
            blocks[entry["lemma"]] = block + 1
            for key, value in reverse_keys(senses, freq, meta["target"], block).items():
                answers.setdefault(key, []).append((value, number))
            for word in [entry["lemma"], *entry["forms"]]:
                forms.update((key, number) for key in keys(word, source) if key)
            kept.append((entry, translation))
        db.executemany("INSERT INTO form VALUES (?, ?)", sorted(forms))
        db.executemany(
            "INSERT INTO reverse VALUES (?, ?, ?)",
            ((key, *answer) for key in sorted(answers) for answer in sorted(answers[key])[:MAX_ANSWERS]),
        )
        db.executemany("INSERT INTO meta VALUES (?, ?)", {**meta, "entries": str(len(kept))}.items())
        db.commit()
        db.execute("ANALYZE")
        db.execute("VACUUM")
    return kept


def block_lines(body):
    text = re.sub(r"<br/>|</div>", "\n", body)
    return [html.unescape(re.sub(r"<[^>]+>", "", line)) for line in text.split("\n") if line.strip()]


def check(path, kept, builder, count):
    with contextlib.closing(sqlite3.connect(f"file:{path}?mode=ro", uri=True)) as db:
        db.row_factory = sqlite3.Row
        one = lambda sql, *args: db.execute(sql, args).fetchone()[0]
        print("integrity:", one("PRAGMA integrity_check"))
        print("entries:", one("SELECT count(*) FROM entry"))
        print("form rows:", one("SELECT count(*) FROM form"))
        print("keys:", one("SELECT count(DISTINCT key) FROM form"))
        print("ambiguous keys:", one("SELECT count(*) FROM (SELECT 1 FROM form GROUP BY key HAVING count(*) > 1)"))
        print("reverse rows:", one("SELECT count(*) FROM reverse"))
        print("reverse keys:", one("SELECT count(DISTINCT key) FROM reverse"))
        print("entries without frequency:", one("SELECT count(*) FROM entry WHERE freq = 0"))
        print("size:", os.path.getsize(path))
        print("meta:", dict(db.execute("SELECT key, value FROM meta").fetchall()))
        print("pos:", {r[0]: r[1] for r in db.execute("SELECT pos, count(*) FROM entry GROUP BY pos ORDER BY 2 DESC")})
        for word in SAMPLES if one("SELECT value FROM meta WHERE key = 'source'") == "de" else ():
            print(f"\n[{word}]")
            for row in db.execute(
                "SELECT e.* FROM form f JOIN entry e ON e.id = f.entry WHERE f.key = ? ORDER BY e.id", (normalize(word),)
            ):
                print(dict(row))
        numbers = random.Random(1).sample(range(1, len(kept) + 1), min(count, len(kept)))
        mismatches = 0
        for number in numbers:
            entry, translation = kept[number - 1]
            row = db.execute("SELECT * FROM entry WHERE id = ?", (number,)).fetchone()
            expected = ["- " + sense for sense in row["senses"].split("\n")] + ([row["note"]] if row["note"] else [])
            actual = [repair(line) for line in block_lines(builder.block(entry, translation)[1])]
            if row["lemma"] != entry["lemma"] or expected != actual:
                mismatches += 1
                print("MISMATCH", entry["lemma"], expected, actual)
        print(f"\ncompared with block(): {len(numbers)}, mismatches: {mismatches}")
    return mismatches == 0


def main():
    parser = argparse.ArgumentParser(description="Build a MaxDic database from a finished dictionary folder.")
    parser.add_argument("pair_dir")
    parser.add_argument("out_dir")
    parser.add_argument("--check", type=int, default=200, help="random entries to compare with the e-reader edition")
    parser.add_argument("--built", default=datetime.date.today().isoformat(), help="the app offers an update if this sorts higher")
    args = parser.parse_args()

    pair_dir = os.path.abspath(args.pair_dir)
    match = re.search(r"-([a-z]{2,3})-([a-z]{2,3})$", pair_dir)
    if not match:
        sys.exit("the folder name must end with -<source>-<target>")
    source, target = match.groups()
    if target not in FUNCTION_WORDS:
        sys.exit(f"no rules for the target language {target}")

    builder = load_builder(pair_dir)
    lexicon = first_existing(pair_dir, ["final/lexicon.jsonl", "data/lexicon_final.jsonl", "data/lexicon.jsonl"])
    translations = os.path.dirname(first_existing(pair_dir, ["final/cache", "full/cache"]))
    meta = {
        "source": source,
        "target": target,
        "built": args.built,
        "license": "CC BY-SA 4.0",
        "attribution": attribution(os.path.join(pair_dir, "build_full.py")),
    }

    os.makedirs(args.out_dir, exist_ok=True)
    path = os.path.join(args.out_dir, f"maxdic-{source}-{target}.db")
    draft = path + ".tmp"
    if os.path.exists(draft):
        os.remove(draft)
    articles = load_articles(builder, lexicon, load_translations(translations, builder), meta)
    kept = write_database(draft, articles, builder, meta)
    if not check(draft, kept, builder, args.check):
        sys.exit("the database differs from the e-reader edition, not saved")
    os.replace(draft, path)
    print(path)


if __name__ == "__main__":
    main()
