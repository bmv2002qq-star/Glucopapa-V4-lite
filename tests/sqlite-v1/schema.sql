-- Isolated SQLite reference fixture: never shipped in an Android APK.
PRAGMA foreign_keys = ON;
CREATE TABLE state (
  id INTEGER PRIMARY KEY CHECK(id=1),
  revision INTEGER NOT NULL CHECK(revision>=0),
  epoch INTEGER NOT NULL CHECK(epoch>=0)
);
INSERT INTO state VALUES(1,0,0);
CREATE TABLE fact (
  fact_id TEXT PRIMARY KEY NOT NULL,
  version INTEGER NOT NULL CHECK(version>=1),
  payload TEXT NOT NULL
);
CREATE TABLE change_log (
  revision INTEGER NOT NULL CHECK(revision>=1),
  ordinal INTEGER NOT NULL CHECK(ordinal>=0),
  fact_id TEXT NOT NULL REFERENCES fact(fact_id),
  version INTEGER NOT NULL CHECK(version>=1),
  payload TEXT NOT NULL,
  PRIMARY KEY(revision,ordinal)
);
CREATE TABLE receipt (
  epoch INTEGER NOT NULL CHECK(epoch>=0),
  owner TEXT NOT NULL,
  request_id TEXT NOT NULL,
  digest TEXT NOT NULL CHECK(length(digest)=64),
  revision INTEGER NOT NULL CHECK(revision>=1),
  PRIMARY KEY(epoch,owner,request_id)
);
