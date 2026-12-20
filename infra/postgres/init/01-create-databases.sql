-- ticketing kullanıcısı POSTGRES_USER olarak image tarafından zaten oluşturulur.
CREATE DATABASE booking_db;
CREATE DATABASE payment_db;
CREATE DATABASE notification_db;
CREATE DATABASE invoice_db;
CREATE DATABASE reporting_db;

-- catalog-service için salt-okunur kullanıcı (yalnızca booking_db SELECT).
-- Parola dev değeridir (.env.example: CATALOG_RO_PASSWORD); init script'inde ortam değişkeni yok, bu yüzden sabit.
CREATE ROLE catalog_ro LOGIN PASSWORD 'catalog_ro';
REVOKE CONNECT ON DATABASE booking_db FROM PUBLIC;
GRANT CONNECT ON DATABASE booking_db TO catalog_ro;
