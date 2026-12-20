#!/bin/sh
# booking_db şeması henüz yok (Flyway sonra oluşturur): şimdiden varsayılan yetkileri ayarla,
# böylece ticketing'in sonradan yarattığı tüm tablolar catalog_ro tarafından okunabilir.
set -e
psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d booking_db <<SQL
GRANT USAGE ON SCHEMA public TO catalog_ro;
ALTER DEFAULT PRIVILEGES FOR ROLE $POSTGRES_USER IN SCHEMA public GRANT SELECT ON TABLES TO catalog_ro;
SQL
