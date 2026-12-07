"""Fit the bundled classifier with only the Python standard library."""

import argparse
from collections import Counter, defaultdict
import json
import math
from pathlib import Path
import random
import re
from zipfile import ZipFile

TOKEN = re.compile(r"[a-z]+(?:'[a-z]+)?")
GREETING_EXAMPLES = (
    "hello", "hello there", "hello and welcome", "hello friend",
    "hello everyone", "hello, lovely to see you", "hello, good to see you",
)


def features(text):
    words = TOKEN.findall(text.lower().replace("’", "'"))
    bigrams = (f"{left} {right}" for left, right in zip(words, words[1:]))
    return tuple(sorted(set(words).union(bigrams)))


def partition(archive, rng):
    groups = defaultdict(list)
    seen = set()
    with ZipFile(archive) as source:
        for file in sorted(source.namelist()):
            if not file.endswith("_labelled.txt") or Path(file).name.startswith("."):
                continue
            for line in source.read(file).decode("utf-8-sig", errors="replace").split("\n"):
                if not line.strip():
                    continue
                text, label = line.rsplit("\t", 1)
                row = features(text)
                if row and row not in seen:
                    groups[(file, int(label))].append(row)
                    seen.add(row)
    train, test = [], []
    for (_, label), rows in groups.items():
        rng.shuffle(rows)
        boundary = len(rows) // 5
        test.extend((row, label) for row in rows[:boundary])
        train.extend((row, label) for row in rows[boundary:])
    return train, test


def train_model(train, rng):
    counts = Counter(term for row, _ in train for term in row)
    # Greetings are supplemental training examples for the hello contract.
    train.extend((features(text), 1) for text in GREETING_EXAMPLES)
    weights = {term: 0.0 for term, count in counts.items() if count >= 2}
    weights.setdefault("hello", 0.0)
    bias = 0.0
    prepared = [(tuple(term for term in row if term in weights), label) for row, label in train]
    for epoch in range(35):
        rng.shuffle(prepared)
        rate = 0.08 / (1 + 0.06 * epoch)
        for row, label in prepared:
            score = bias + sum(weights[term] for term in row)
            error = label - 1 / (1 + math.exp(-score))
            for term in row:
                weights[term] += rate * (error - 0.012 * weights[term])
            bias += rate * error
    return bias, weights


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("archive", type=Path, help="UCI Sentiment Labelled Sentences ZIP")
    parser.add_argument("output", type=Path, help="TSV file for Java inference")
    args = parser.parse_args()
    rng = random.Random(331)
    train, test = partition(args.archive, rng)
    if not train or not test:
        raise ValueError("No labeled rows found in the supplied ZIP")
    uci_training_rows = len(train)
    bias, weights = train_model(train, rng)
    scores = [(bias + sum(weights.get(word, 0) for word in row), label) for row, label in test]
    covered = [(score, label) for score, label in scores if abs(score) >= 0.30]
    args.output.write_text(
        f"__bias__\t{bias:.9f}\n"
        + "".join(f"{term}\t{weights[term]:.9f}\n" for term in sorted(weights)),
        encoding="utf-8",
        newline="\n",
    )
    print(json.dumps({
        "uci_training_rows": uci_training_rows,
        "greeting_examples": len(GREETING_EXAMPLES),
        "test_rows": len(test),
        "features": len(weights),
        "binary_accuracy": round(sum((score >= 0) == label for score, label in scores) / len(scores), 4),
        "covered_fraction": round(len(covered) / len(scores), 4),
        "covered_accuracy": round(sum((score >= 0) == label for score, label in covered) / len(covered), 4),
        "hello_logit": round(bias + weights["hello"], 4),
    }, indent=2))


if __name__ == "__main__":
    main()
