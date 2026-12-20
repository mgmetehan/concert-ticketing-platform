-- infra/postgres/init ile aynı yetki modeli: catalog_ro yalnızca SELECT
create role catalog_ro login password 'catalog_ro';
grant usage on schema public to catalog_ro;
alter default privileges in schema public grant select on tables to catalog_ro;
