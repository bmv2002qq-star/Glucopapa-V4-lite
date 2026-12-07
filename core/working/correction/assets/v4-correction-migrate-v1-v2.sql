CREATE TABLE core_correction_event (
  profile_id TEXT NOT NULL,
  fact_id TEXT NOT NULL,
  fact_version INTEGER NOT NULL CHECK(fact_version BETWEEN 2 AND 9007199254740991),
  epoch INTEGER NOT NULL CHECK(epoch BETWEEN 0 AND 9007199254740991),
  sequence INTEGER NOT NULL CHECK(sequence BETWEEN 1 AND 9007199254740991),
  owner TEXT NOT NULL,
  kind TEXT NOT NULL CHECK((owner='M02' AND kind='MEAL') OR (owner='M03' AND kind='INJECTION')),
  state TEXT NOT NULL CHECK(state IN ('CONFIRMED','VOIDED')),
  occurred_at_utc TEXT,
  confirmed_at_utc TEXT NOT NULL,
  payload BLOB,
  CHECK((state='VOIDED' AND payload IS NULL AND occurred_at_utc IS NULL)
     OR (state='CONFIRMED' AND typeof(payload)='blob' AND length(payload) BETWEEN 1 AND 131072
                           AND occurred_at_utc IS NOT NULL)),
  PRIMARY KEY(profile_id,fact_id,fact_version),
  UNIQUE(profile_id,sequence),
  FOREIGN KEY(profile_id,fact_id) REFERENCES core_fact(profile_id,fact_id)
) WITHOUT ROWID;
-- @statement
CREATE TABLE core_correction_receipt (
  profile_id TEXT NOT NULL,
  epoch INTEGER NOT NULL CHECK(epoch BETWEEN 0 AND 9007199254740991),
  actor TEXT NOT NULL CHECK(actor IN ('M01','M02','M03')),
  request_id TEXT NOT NULL CHECK(length(request_id) BETWEEN 1 AND 128),
  fact_id TEXT NOT NULL,
  fact_version INTEGER NOT NULL CHECK(fact_version BETWEEN 2 AND 9007199254740991),
  digest TEXT NOT NULL CHECK(length(digest)=64 AND digest NOT GLOB '*[^0-9a-f]*'),
  PRIMARY KEY(profile_id,epoch,actor,request_id),
  UNIQUE(profile_id,fact_id,fact_version),
  FOREIGN KEY(profile_id,fact_id,fact_version) REFERENCES core_correction_event(profile_id,fact_id,fact_version)
) WITHOUT ROWID;
-- @statement
CREATE TRIGGER core_correction_base_match BEFORE INSERT ON core_correction_event BEGIN
  SELECT CASE WHEN NOT EXISTS (
    SELECT 1 FROM core_fact f JOIN core_profile p ON p.profile_id=f.profile_id
    WHERE f.profile_id=NEW.profile_id AND f.fact_id=NEW.fact_id AND f.owner=NEW.owner
      AND f.kind=NEW.kind AND p.epoch=NEW.epoch
  ) THEN RAISE(ABORT,'correction base mismatch') END;
  SELECT CASE WHEN NEW.sequence != 1+COALESCE((SELECT MAX(sequence) FROM core_correction_event
    WHERE profile_id=NEW.profile_id),0) THEN RAISE(ABORT,'correction sequence mismatch') END;
  SELECT CASE WHEN NEW.fact_version != 1+COALESCE((SELECT MAX(fact_version) FROM core_correction_event
    WHERE profile_id=NEW.profile_id AND fact_id=NEW.fact_id),1) THEN RAISE(ABORT,'correction version mismatch') END;
END;
-- @statement
CREATE TRIGGER core_correction_receipt_match BEFORE INSERT ON core_correction_receipt BEGIN
  SELECT CASE WHEN NOT EXISTS (
    SELECT 1 FROM core_correction_event c WHERE c.profile_id=NEW.profile_id AND c.fact_id=NEW.fact_id
      AND c.fact_version=NEW.fact_version AND c.epoch=NEW.epoch AND (NEW.actor='M01' OR NEW.actor=c.owner)
  ) THEN RAISE(ABORT,'correction receipt scope mismatch') END;
  SELECT CASE WHEN EXISTS (SELECT 1 FROM core_fact f WHERE f.profile_id=NEW.profile_id AND f.epoch=NEW.epoch
      AND f.owner=NEW.actor AND f.request_id=NEW.request_id) THEN RAISE(ABORT,'request is a creation') END;
END;
-- @statement
CREATE TRIGGER core_correction_event_no_update BEFORE UPDATE ON core_correction_event BEGIN
  SELECT RAISE(ABORT,'immutable correction');
END;
-- @statement
CREATE TRIGGER core_correction_event_no_delete BEFORE DELETE ON core_correction_event BEGIN
  SELECT RAISE(ABORT,'immutable correction');
END;
-- @statement
CREATE TRIGGER core_correction_receipt_no_update BEFORE UPDATE ON core_correction_receipt BEGIN
  SELECT RAISE(ABORT,'immutable correction receipt');
END;
-- @statement
CREATE TRIGGER core_correction_receipt_no_delete BEFORE DELETE ON core_correction_receipt BEGIN
  SELECT RAISE(ABORT,'immutable correction receipt');
END;
