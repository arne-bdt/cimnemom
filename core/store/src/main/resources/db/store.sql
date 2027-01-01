-- Each row of a version never changes. A version exists before an entry names it, and then nobody can see it.
create schema if not exists store;

create table if not exists store.version (
  id uuid primary key,
  part text not null,
  base uuid references store.version,  -- a complete version. The statements of this version are the difference from it
  statements int not null,             -- the number of the saved statements: all, or the added and the removed ones
  inputs uuid[] not null               -- the versions that a calculation used
);
create index if not exists version_base on store.version (base);

create table if not exists store.version_bytes (
  version uuid references store.version on delete cascade,
  removed boolean,
  block int,
  bytes bytea not null,                -- Jelly, compressed with Deflate
  primary key (version, removed, block)
);
alter table store.version_bytes alter column bytes set storage external;

create table if not exists store.change (
  id uuid primary key,
  history uuid not null,
  number int not null,
  at timestamptz not null,
  who text not null,
  text text not null,
  parts text[] not null,
  unique (history, number)
);

-- The state with the number n contains the entries with since <= n that did not end before or at n.
create table if not exists store.entry (
  history uuid,
  part text,
  from_time timestamptz,
  until_time timestamptz not null,
  version uuid not null references store.version,
  since int,
  ended int,
  primary key (history, part, from_time, since)
);
create index if not exists entry_version on store.entry (version);
