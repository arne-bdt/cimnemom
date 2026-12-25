-- The dataset that the permissions of a dataset come from. For a scenario, this is the first source. For all others, it is the dataset itself.
CREATE TABLE dataset_source (
    dataset text PRIMARY KEY,
    source  text NOT NULL
);
