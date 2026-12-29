-- The user count (since app version 2.1.0). The first session of an install in a UTC week or month with 1 minute of
-- active time has the mark `user_week` or `user_month`. The sum of the marks in a week or a month is the number of users.
ALTER TABLE app_daily ADD COLUMN user_week INTEGER NOT NULL DEFAULT 0;
ALTER TABLE app_daily ADD COLUMN user_month INTEGER NOT NULL DEFAULT 0;
