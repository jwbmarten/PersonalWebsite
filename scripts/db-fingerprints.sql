-- Aggregate fingerprints of every table in the public schema (docs/regression-checklist.md,
-- Database): per table its row count and an md5 over the md5 of each row in primary-key order.
-- Only counts and hashes are printed: never rows, IPs, user agents, referrers or Discord IDs.
-- Read-only. Used by scripts/backup-prod-db.sh --verify and the migration rehearsals.
--
--   psql -X -At -v ON_ERROR_STOP=1 -f scripts/db-fingerprints.sql
--   psql ... -v page_views_max=12345 -f ...   # page_views is append-only: compare up to an id
--
-- Output: one line per table, "table|rows|hash" (page_views also shows the id bound used).
\if :{?page_views_max}
\else
\set page_views_max 9223372036854775807
\endif
\set QUIET on
begin transaction isolation level repeatable read read only;
\set QUIET off
with tables as (
  select c.relname as name,
         (select string_agg(quote_ident(a.attname), ', ' order by k.ord)
            from unnest(i.indkey) with ordinality k(attnum, ord)
            join pg_attribute a on a.attrelid = c.oid and a.attnum = k.attnum) as pk
  from pg_class c
  join pg_namespace n on n.oid = c.relnamespace
  left join pg_index i on i.indrelid = c.oid and i.indisprimary
  where n.nspname = 'public' and c.relkind = 'r'
),
bound as (
  select least(:'page_views_max'::bigint,
               coalesce((select max(id) from page_views), 0)) as id
  where to_regclass('public.page_views') is not null
),
queries as (
  select name,
         format('select count(*) as c, md5(coalesce(string_agg(md5(t::text), %L order by %s), %L)) as h from %I t %s',
                '', coalesce(pk, 'md5(t::text)'), '', name,
                case when name = 'page_views' then 'where id <= ' || (select id from bound) else '' end) as q
  from tables
)
select name
       || case when name = 'page_views' then ' (id <= ' || (select id from bound) || ')' else '' end
       || '|' || (xpath('/row/c/text()', x))[1]::text
       || '|' || (xpath('/row/h/text()', x))[1]::text
from queries, lateral query_to_xml(q, false, true, '') as x
order by name;
\set QUIET on
commit;
