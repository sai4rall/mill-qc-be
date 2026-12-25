# Regenerate the database document and diagram

Run from this folder after a schema change (backend started once so Flyway has migrated `qc_db`):

```bash
PSQL="/opt/homebrew/opt/postgresql@17/bin/psql -U qc -d qc_db -At -F|"
$PSQL -c "select table_name, column_name, case when data_type='character varying' then 'varchar('||character_maximum_length||')' when data_type='numeric' then 'numeric('||numeric_precision||','||numeric_scale||')' when data_type like 'timestamp%' then 'timestamp' else data_type end, is_nullable, coalesce(column_default,'') from information_schema.columns where table_schema='public' and table_name<>'flyway_schema_history' order by table_name, ordinal_position" > cols.txt
$PSQL -c "select tablename, indexname, regexp_replace(indexdef, '.*USING btree ', ''), case when indexdef like 'CREATE UNIQUE%' then 'unique' else '' end from pg_indexes where schemaname='public' and tablename<>'flyway_schema_history' order by 1,2" > idx.txt
python3 gen_db_docs.py cols.txt ..          # qc-database.drawio + qc-database.svg
python3 gen_db_md.py cols.txt idx.txt ../DATABASE.md
```

Keys (PK / FK / UK), table purposes and diagram placement are listed at the top of the two scripts: add a new table or
foreign key there too (the scripts stop with an error if a table is missing).
