"""Host-only contract checks. The files are opaque synthetic byte fixtures, not encryption."""
import hashlib
import hmac
import os
from pathlib import Path
import re
import sqlite3
import subprocess
import sys
import tempfile
import unittest
import uuid


SCHEMA = """
CREATE TABLE head(
    slot INTEGER PRIMARY KEY CHECK(slot=1), epoch INTEGER NOT NULL, revision INTEGER NOT NULL
) STRICT;
CREATE TABLE fact(id TEXT PRIMARY KEY) STRICT;
CREATE TABLE restore_receipt(
    new_epoch INTEGER PRIMARY KEY, operation_id TEXT NOT NULL UNIQUE,
    old_epoch INTEGER NOT NULL, old_revision INTEGER NOT NULL,
    restored_revision INTEGER NOT NULL, original_name TEXT NOT NULL UNIQUE,
    original_digest TEXT NOT NULL CHECK(length(original_digest)=64),
    CHECK(new_epoch > old_epoch)
) STRICT;
INSERT INTO head VALUES(1,0,1);
INSERT INTO fact VALUES('original');
"""
NAME = re.compile(r"original-[0-9a-f]{32}\.gp4w\Z")
OPAQUE_ORIGINAL = b"opaque synthetic original bytes"


def connect(root):
    db = sqlite3.connect(root / "stand.sqlite", isolation_level=None)
    db.execute("PRAGMA synchronous=FULL")
    return db


def install(root):
    with connect(root) as db:
        db.execute("PRAGMA journal_mode=WAL")
        db.executescript(SCHEMA)


def publish(root, operation, data):
    dest = root / ("original-" + operation + ".gp4w")
    pending = root / ("pending-" + operation)
    with pending.open("xb") as file:
        file.write(data)
        file.flush()
        os.fsync(file.fileno())
    # Fixture directory is private; refuse basename reuse and fsync the resulting name.
    try:
        os.link(pending, dest, follow_symlinks=False)
    finally:
        pending.unlink()
    fd = os.open(root, os.O_RDONLY | os.O_DIRECTORY)
    try:
        os.fsync(fd)
    finally:
        os.close(fd)
    return dest.name, hashlib.sha256(data).hexdigest()


def replace(root, phase):
    operation = uuid.uuid4().hex
    original = OPAQUE_ORIGINAL if phase == "after" else b"uncommitted fixture " + operation.encode("ascii")
    name, digest = publish(root, operation, original)
    with connect(root) as db:
        db.execute("BEGIN IMMEDIATE")
        old_epoch, old_rev = db.execute("SELECT epoch,revision FROM head").fetchone()
        new_epoch = old_epoch + 1
        db.execute("DELETE FROM fact")
        db.execute("INSERT INTO fact VALUES('restored')")
        db.execute("UPDATE head SET epoch=?,revision=1 WHERE slot=1", (new_epoch,))
        db.execute("INSERT INTO restore_receipt VALUES(?,?,?,?,?,?,?)",
                   (new_epoch, operation, old_epoch, old_rev, 1, name, digest))
        if phase == "before":
            os._exit(41)
        db.commit()
        if phase == "after":
            os._exit(42)


def state(root):
    with connect(root) as db:
        return (db.execute("SELECT epoch,revision FROM head").fetchone(),
                db.execute("SELECT id FROM fact ORDER BY id").fetchall(),
                db.execute("SELECT count(*) FROM restore_receipt").fetchone()[0])


def recover_original(root):
    with connect(root) as db:
        entry = db.execute("""
            SELECT r.original_name,r.original_digest FROM restore_receipt r
            JOIN head h ON h.epoch=r.new_epoch
            WHERE h.revision>=r.restored_revision
        """).fetchone()
    if not entry:
        return None
    basename, expected = entry
    if not NAME.fullmatch(basename):
        raise ValueError("invalid receipt basename")
    with os.fdopen(os.open(root / basename, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK), "rb") as file:
        data = file.read(1025)
    if len(data) > 1024 or not hmac.compare_digest(hashlib.sha256(data).hexdigest(), expected):
        raise ValueError("original does not match receipt digest")
    return data


class ReceiptContract(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        install(self.root)

    def interrupt(self, phase, expected_exit):
        result = subprocess.run([sys.executable, __file__, "--child", str(self.root), phase], timeout=10)
        self.assertEqual(result.returncode, expected_exit)

    def test_before_commit_rolls_back_fact_head_and_receipt(self):
        self.interrupt("before", 41)
        self.assertEqual(state(self.root), ((0, 1), [("original",)], 0))
        self.assertIsNone(recover_original(self.root))
        self.assertEqual(len(list(self.root.glob("original-*.gp4w"))), 1)

    def test_after_commit_survives_missing_reply_and_newest_orphan(self):
        # Existing orphan from before commit and a newer orphan from a later failed operation.
        self.interrupt("before", 41)
        self.interrupt("after", 42)
        self.assertEqual(state(self.root), ((1, 1), [("restored",)], 1))
        self.interrupt("before", 41)
        self.assertEqual(state(self.root), ((1, 1), [("restored",)], 1))
        name, _ = publish(self.root, uuid.uuid4().hex, b"newest but never committed")
        os.utime(self.root / name, (2_000_000_000, 2_000_000_000))
        self.assertEqual(recover_original(self.root), OPAQUE_ORIGINAL)
        with connect(self.root) as db:
            db.execute("BEGIN IMMEDIATE")
            db.execute("INSERT INTO fact VALUES('new edit')")
            db.execute("UPDATE head SET revision=2 WHERE slot=1")
            db.commit()
        self.assertEqual(state(self.root), ((1, 2), [("new edit",), ("restored",)], 1))
        self.assertEqual(recover_original(self.root), OPAQUE_ORIGINAL)

    def test_digest_mismatch_fails_without_fallback_or_mutation(self):
        self.interrupt("after", 42)
        with connect(self.root) as db:
            name = db.execute("SELECT original_name FROM restore_receipt").fetchone()[0]
        (self.root / name).write_bytes(b"wrong even if a good copy exists")
        publish(self.root, uuid.uuid4().hex, OPAQUE_ORIGINAL)
        before = state(self.root)
        with self.assertRaisesRegex(ValueError, "digest"):
            recover_original(self.root)
        self.assertEqual(state(self.root), before)


if __name__ == "__main__":
    if len(sys.argv) == 4 and sys.argv[1] == "--child":
        replace(Path(sys.argv[2]), sys.argv[3])
    else:
        unittest.main()
