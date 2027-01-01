-- What the store does not know. Each row of a study comes with its first change, in the same transaction.
create schema if not exists grid;

create table if not exists grid.study (
  history uuid primary key,
  title text not null,
  from_time timestamptz not null,
  until_time timestamptz not null,
  time_zone text not null              -- it tells when a day starts
);

create table if not exists grid.profile (
  id text primary key,                 -- the keyword of the profile, for example SSH
  position int not null,               -- the first profile gets a property that more than one profile contains
  applies text not null                -- how long one file applies in a study
);

create table if not exists grid.required_check (
  name text primary key                -- a finding of this check stops the save
);
