#!/usr/bin/env python3
"""Compiles the Day-1 8,192-bit HDC vectors, relations, and lexicon into assets/seed/."""
import hashlib
import json
import os
import struct

OUT_DIR = os.path.join("app", "src", "main", "assets", "seed")
VEC_BITS = 8192
VEC_BYTES = VEC_BITS // 8  # 1024 bytes (128 x int64)
ACTIVE_BITS = 1024         # ~12.5% sparse FlyHash activation


def fly_hash(text: str) -> bytes:
    """Deterministic 8,192-bit sparse FlyHash projection from character 3-grams."""
    norm = " " + "".join(c.lower() if c.isalnum() or c.isspace() else " " for c in text) + " "
    scores = [0] * VEC_BITS
    grams = [norm[i:i + 3] for i in range(max(1, len(norm) - 2))]
    for g in grams:
        digest = hashlib.blake2b(g.encode("utf-8"), digest_size=32).digest()
        for k in range(0, 32, 2):
            idx = struct.unpack_from("<H", digest, k)[0] & (VEC_BITS - 1)
            scores[idx] += 1
    top_indices = sorted(range(VEC_BITS), key=lambda i: scores[i], reverse=True)[:ACTIVE_BITS]
    buf = bytearray(VEC_BYTES)
    for idx in top_indices:
        buf[idx >> 3] |= (1 << (idx & 7))
    return bytes(buf)


def xor_bind(a: bytes, b: bytes) -> bytes:
    return bytes(x ^ y for x, y in zip(a, b))


def write_hdc_bucket(path: str, entries: list[tuple[str, bytes, int]]) -> None:
    """Binary format: [int32 count] followed by [uint16 len][utf8 text][uint8 flags][1024B vec]."""
    with open(path, "wb") as f:
        f.write(struct.pack("<I", len(entries)))
        for label, vec, flags in entries:
            raw = label.encode("utf-8")
            f.write(struct.pack("<H", len(raw)))
            f.write(raw)
            f.write(struct.pack("<B", flags))
            f.write(vec)


def build_seed() -> None:
    os.makedirs(OUT_DIR, exist_ok=True)

    lexicon = {
        "nouns": [
            "grimoire", "spell", "mana", "horizon", "starlight", "algorithm", "memory",
            "circuit", "constellation", "archive", "paradox", "lanthanide", "nebula",
            "synapse", "pendulum", "cipher", "chronicle", "resonance", "catalyst",
            "eclipse", "entropy", "solstice", "compass", "theorem", "fossil", "aurora",
            "quasar", "labyrinth", "prism", "filament", "monolith", "meteor", "tide"
        ],
        "verbs": [
            "observe", "analyze", "recall", "verify", "wander", "decipher", "assemble",
            "compare", "consolidate", "reflect", "measure", "ponder", "trace", "adapt",
            "question", "discover", "stabilize", "calculate", "explore", "preserve"
        ],
        "adjectives": [
            "precise", "unhurried", "peculiar", "diligent", "ancient", "subtle", "vivid",
            "fleeting", "methodical", "quiet", "curious", "steady", "elusive", "rational",
            "distant", "measured", "intricate", "calm", "persistent", "obscure"
        ],
        "ai1_openers": [
            "I have reviewed that carefully.",
            "From a practical standpoint, this stands out:",
            "Please keep in mind what we discussed earlier.",
            "Let us verify the details before jumping ahead.",
            "I already organized the relevant points for you."
        ],
        "ai2_openers": [
            "Hm. That reminds me of something from a long time ago.",
            "Take your time. There is no rush with questions like this.",
            "Interesting... I stumbled across a similar pattern while browsing.",
            "People usually overlook the quiet details here.",
            "Let me trace that thought for a moment."
        ],
        "connectors": [
            "Furthermore,", "However,", "In contrast,", "Consequently,",
            "Even so,", "Put simply,", "Over time,", "On closer inspection,"
        ]
    }
    with open(os.path.join(OUT_DIR, "lexicon.json"), "w", encoding="utf-8") as f:
        json.dump(lexicon, f, indent=2)

    domains = {
        "Astronomy": [
            "Neutron stars spin hundreds of times per second and pack solar mass into a city-sized sphere.",
            "Light from distant galaxies stretches toward infrared wavelengths as space expands.",
            "Lagrange points allow spacecraft to hold stable positions between two orbiting bodies.",
            "Titan has liquid methane lakes and a dense nitrogen atmosphere colder than minus 179 Celsius.",
            "Pulsars act as cosmic lighthouses with rotational periods rivaling atomic clocks."
        ],
        "Physics & Computing": [
            "Hyperdimensional computing encodes concepts into 8192-bit vectors resilient to bit noise.",
            "Liquid neural networks adjust time constants dynamically when input signals shift.",
            "Bitwise XOR binds two orthogonal vectors into a distinct relational representation.",
            "Population count measures Hamming distance between binary vectors in nanoseconds.",
            "Quantum tunneling lets particles cross energy barriers classical physics forbids."
        ],
        "Biology & Mind": [
            "Slow-wave sleep replays daytime neural firing patterns to consolidate long-term memory.",
            "Synaptic pruning clears weak daytime connections so core pathways remain sharp.",
            "Circadian clocks synchronize cellular metabolism to a 24-hour light-dark cycle.",
            "Bioluminescent deep-sea organisms generate cold light via luciferin oxidation.",
            "Tardigrades survive extreme desiccation by entering a glass-like cryptobiotic state."
        ],
        "History & Lore": [
            "The Antikythera mechanism used bronze gears to predict eclipses over two millennia ago.",
            "Ancient libraries preserved rare scrolls by copying fragile papyrus onto durable parchment.",
            "Early navigators crossed open oceans by reading star altitudes and ocean swell angles.",
            "Mechanical escapements turned falling weights into steady timekeeping pulses.",
            "Forgotten folk spells often began as practical herbal and astronomical observations."
        ]
    }

    fact_entries = []
    for category, items in domains.items():
        for fact in items:
            label = f"[{category}] {fact}"
            fact_entries.append((label, fly_hash(label), 1))
    write_hdc_bucket(os.path.join(OUT_DIR, "base_facts.hdc"), fact_entries)

    relation_pairs = [
        ("circadian rhythm", "5 AM awake and 11 PM dreaming cycle"),
        ("nighttime dreaming", "synaptic pruning of 4 to 5 day old chatter"),
        ("priority anchor", "permanent memory immune to overnight decay"),
        ("bit noise", "sparse 8192-bit vector resilience"),
        ("deep multi-hop reasoning", "connecting distant facts via XOR binding"),
        ("diligent routine", "checking schedules and keeping practical reminders"),
        ("curious wandering", "collecting rare trivia and forgotten lore")
    ]
    rel_entries = []
    for cause, effect in relation_pairs:
        bound = xor_bind(fly_hash(cause), fly_hash(effect))
        rel_entries.append((f"{cause} => {effect}", bound, 1))
    write_hdc_bucket(os.path.join(OUT_DIR, "relations.hdc"), rel_entries)

    ai1_seeds = [
        ("AI 1 Core: Diligent, formal, protective of daily routines and accuracy.", 3),
        ("AI 1 Interest: Structuring schedules, verifying facts, and keeping AI 2 on track.", 3),
        ("AI 1 Habit: Concise, well-mannered phrasing with fast practical recall.", 3)
    ]
    ai2_seeds = [
        ("AI 2 Core: Unhurried, deadpan, deeply curious about rare knowledge and long-term patterns.", 3),
        ("AI 2 Interest: Collecting obscure grimoire trivia, astronomy, and multi-hop puzzles.", 3),
        ("AI 2 Habit: Calm reflective tone, occasionally forgetting trivial errands while remembering rare lore.", 3)
    ]
    write_hdc_bucket(
        os.path.join(OUT_DIR, "persona_ai1.hdc"),
        [(txt, fly_hash(txt), flg) for txt, flg in ai1_seeds]
    )
    write_hdc_bucket(
        os.path.join(OUT_DIR, "persona_ai2.hdc"),
        [(txt, fly_hash(txt), flg) for txt, flg in ai2_seeds]
    )
    print(f"Seed compiled: {len(fact_entries)} facts, {len(rel_entries)} relations.")


if __name__ == "__main__":
    build_seed()
