CREATE TABLE core_profile (
    profile_id TEXT PRIMARY KEY NOT NULL CHECK(length(profile_id) BETWEEN 1 AND 128),
    epoch INTEGER NOT NULL CHECK(typeof(epoch)='integer' AND epoch BETWEEN 0 AND 9007199254740991),
    revision INTEGER NOT NULL CHECK(typeof(revision)='integer' AND revision BETWEEN 0 AND 9007199254740991)
) WITHOUT ROWID;
-- @statement
CREATE TABLE core_fact (
    profile_id TEXT NOT NULL,
    fact_id TEXT NOT NULL CHECK(length(fact_id)=36),
    owner TEXT NOT NULL,
    kind TEXT NOT NULL CHECK((kind='MEAL' AND owner='M02') OR (kind='INJECTION' AND owner='M03')),
    request_id TEXT NOT NULL CHECK(length(request_id) BETWEEN 1 AND 128),
    request_digest TEXT NOT NULL CHECK(length(request_digest)=64 AND request_digest NOT GLOB '*[^0-9a-f]*'),
    epoch INTEGER NOT NULL CHECK(typeof(epoch)='integer' AND epoch BETWEEN 0 AND 9007199254740991),
    revision INTEGER NOT NULL CHECK(typeof(revision)='integer' AND revision BETWEEN 1 AND 9007199254740991),
    occurred_at_utc TEXT NOT NULL CHECK(length(occurred_at_utc) BETWEEN 20 AND 30),
    occurred_order_utc TEXT GENERATED ALWAYS AS (
        substr(occurred_at_utc,1,19) || '.' ||
        substr(CASE WHEN length(occurred_at_utc)=20 THEN ''
                    ELSE substr(occurred_at_utc,21,length(occurred_at_utc)-21)
               END || '000000000',1,9) || 'Z'
    ) VIRTUAL,
    confirmed_at_utc TEXT NOT NULL CHECK(length(confirmed_at_utc) BETWEEN 20 AND 30),
    meal_fact_id TEXT CHECK(meal_fact_id IS NULL OR (kind='INJECTION' AND length(meal_fact_id)=36)),
    payload BLOB NOT NULL CHECK(typeof(payload)='blob' AND length(payload) BETWEEN 1 AND 131072),
    PRIMARY KEY(profile_id,fact_id),
    UNIQUE(profile_id,epoch,owner,request_id),
    UNIQUE(profile_id,revision),
    FOREIGN KEY(profile_id) REFERENCES core_profile(profile_id),
    FOREIGN KEY(profile_id,meal_fact_id) REFERENCES core_fact(profile_id,fact_id)
) WITHOUT ROWID;
-- @statement
CREATE INDEX core_fact_period ON core_fact(profile_id,occurred_order_utc,fact_id);
-- @statement
CREATE TRIGGER core_fact_check_insert BEFORE INSERT ON core_fact BEGIN
    SELECT CASE WHEN EXISTS (
        SELECT 1 FROM core_fact f WHERE f.profile_id=NEW.profile_id AND
            (f.fact_id=NEW.fact_id OR (f.owner=NEW.owner AND f.epoch=NEW.epoch AND f.request_id=NEW.request_id))
    ) THEN RAISE(ABORT,'fact or request already exists') END;
    SELECT CASE WHEN NOT EXISTS (
        SELECT 1 FROM core_profile p WHERE p.profile_id=NEW.profile_id
            AND p.epoch=NEW.epoch AND p.revision+1=NEW.revision
    ) THEN RAISE(ABORT,'revision or epoch fence') END;
    SELECT CASE WHEN NEW.meal_fact_id IS NOT NULL AND NOT EXISTS (
        SELECT 1 FROM core_fact f WHERE f.profile_id=NEW.profile_id
            AND f.fact_id=NEW.meal_fact_id AND f.kind='MEAL'
    ) THEN RAISE(ABORT,'invalid meal link') END;
END;
-- @statement
CREATE TRIGGER core_fact_advance_revision AFTER INSERT ON core_fact BEGIN
    UPDATE core_profile SET revision=NEW.revision WHERE profile_id=NEW.profile_id;
END;
-- @statement
CREATE TRIGGER core_fact_immutable BEFORE UPDATE ON core_fact BEGIN
    SELECT RAISE(ABORT,'fact is immutable');
END;
-- @statement
CREATE TRIGGER core_fact_no_delete BEFORE DELETE ON core_fact BEGIN
    SELECT RAISE(ABORT,'fact is immutable');
END;
