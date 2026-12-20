.PHONY: up down reset ps logs wait-infra psql build test seed invariants e2e chaos load run platform-up local-up local-down local-status

COMPOSE ?= docker compose
# down/reset tüm profilleri kapsar; yoksa apps/observability container'ları ayakta kalıp sıfırlanan altyapıyla uyumsuz çalışır
ALL_PROFILES = --profile apps --profile observability --profile loadtest
PSQL = docker exec -i ctp-postgres psql -U ticketing -d booking_db

up:
	$(COMPOSE) up -d --wait

down:
	$(COMPOSE) $(ALL_PROFILES) down

# volume'larla birlikte siler
reset:
	$(COMPOSE) $(ALL_PROFILES) down -v

ps:
	$(COMPOSE) ps

logs:
	$(COMPOSE) logs -f --tail=100

wait-infra:
	./scripts/wait-for-infra.sh

psql:
	docker exec -it ctp-postgres psql -U ticketing -d booking_db

build:
	./gradlew build -x test

test:
	./gradlew test

seed:
	@./scripts/wait-for-infra.sh --platform
	set -a; . ./.env; set +a; ./gradlew :booking-service:bootRun --args='--spring.profiles.active=local --seed.exit-after-run=true --server.port=0 --eureka.client.enabled=false'

# çıktı boş olmalı
invariants:
	@out="$$($(PSQL) -v ON_ERROR_STOP=1 -tA < scripts/invariant-check.sql)" || exit 1; \
	if [ -n "$$out" ]; then echo "INVARIANT VIOLATIONS:"; echo "$$out"; exit 1; fi; echo "invariants OK"

e2e:
	./scripts/e2e-happy-path.sh

chaos:
	@for f in scripts/chaos/[0-9]*.sh; do $$f || exit 1; done

load:
	./scripts/load.sh

# host'ta tek uygulama: make run SVC=booking-service
run:
	@test -n "$(SVC)" || (echo "SVC=<modül> gerekli"; exit 1)
	@case "$(SVC)" in config-server|discovery-server) ./scripts/wait-for-infra.sh;; *) ./scripts/wait-for-infra.sh --platform;; esac
	set -a; . ./.env; set +a; ./gradlew :$(SVC):bootRun --args='--spring.profiles.active=local'

PLATFORM = config-server discovery-server
APPS = api-gateway queue-service catalog-service booking-service payment-service notification-service invoice-service reporting-service

platform-up: wait-infra
	./scripts/local-run.sh start $(PLATFORM)

local-up: platform-up
	./scripts/local-run.sh start $(APPS)

local-down:
	./scripts/local-run.sh stop $(APPS) $(PLATFORM)

local-status:
	./scripts/local-run.sh status $(PLATFORM) $(APPS)
