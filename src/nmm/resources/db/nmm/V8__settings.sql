-- The values that an administrator selected for all users. The value is JSON.
CREATE TABLE default_setting (
    name        text PRIMARY KEY,
    value       text NOT NULL,
    can_change  boolean NOT NULL
);
-- The values that a user selected. The service keeps them if an administrator does not permit own values for some time.
CREATE TABLE user_setting (
    user_name  text NOT NULL,
    name       text NOT NULL,
    value      text NOT NULL,
    PRIMARY KEY (user_name, name)
);
