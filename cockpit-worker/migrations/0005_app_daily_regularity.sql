-- B-103 (since app version 2.1.0): the session that counts the 2nd, the 4th or the 8th day with use of an install in a
-- UTC month has the mark `user_month_d2`, `user_month_d4` or `user_month_d8`. With `user_month` (the 1st day), the sums of
-- a month give the groups randoms, occasionals, regulars and ultras.
ALTER TABLE app_daily ADD COLUMN user_month_d2 INTEGER NOT NULL DEFAULT 0;
ALTER TABLE app_daily ADD COLUMN user_month_d4 INTEGER NOT NULL DEFAULT 0;
ALTER TABLE app_daily ADD COLUMN user_month_d8 INTEGER NOT NULL DEFAULT 0;
