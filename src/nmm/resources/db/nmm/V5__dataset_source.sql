-- The dataset that the permissions of a dataset come from. For a scenario, this is the first source. For all others, it is the dataset itself.
-- All names are in lower case, because the store does not distinguish the case of a name.
CREATE TABLE dataset_source (
    dataset text PRIMARY KEY,
    source  text NOT NULL
);
