-- The headers of the received models. Each row comes with the change that saved the model.
create schema if not exists exchange;

create table if not exists exchange.received (
  change uuid,
  model text,                          -- the identifier in the header
  parts text[] not null,               -- the profiles that the import made from it
  header text not null,                -- N-Triples
  primary key (change, model)
);
