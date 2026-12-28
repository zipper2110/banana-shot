-- The new installer downloads of each hour (B-90). A burst in one hour is probably a program, not people.
-- `hour` is the start of the UTC hour of the snapshot that found the downloads, in milliseconds. After a failed run,
-- the next snapshot gets the downloads of both hours. Only an hour with downloads has a row.
CREATE TABLE IF NOT EXISTS download_hour (
  hour INTEGER NOT NULL,
  release_tag TEXT NOT NULL,
  asset_name TEXT NOT NULL,
  downloads INTEGER NOT NULL,
  PRIMARY KEY (hour, release_tag, asset_name),
  CHECK (downloads > 0)
);
