.PHONY: up down reset ps logs wait-infra psql build test seed invariants e2e chaos load run

COMPOSE ?= docker compose
PSQL = docker exec -i ctp-postgres psql -U ticketing -d booking_db

up:
	$(COMPOSE) up -d --wait

down:
	$(COMPOSE) down

# volume'larla birlikte siler
reset:
	$(COMPOSE) down -v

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
	@echo "seed: T09'da bağlanacak"; exit 1

# çıktı boş olmalı
invariants:
	@$(PSQL) -v ON_ERROR_STOP=1 < scripts/invariant-check.sql

e2e:
	./scripts/e2e-happy-path.sh

chaos:
	@for f in scripts/chaos/*.sh; do $$f || exit 1; done

load:
	$(COMPOSE) --profile loadtest run --rm k6

# host'ta tek uygulama: make run SVC=booking-service
run: wait-infra
	@test -n "$(SVC)" || (echo "SVC=<modül> gerekli"; exit 1)
	set -a; . ./.env; set +a; ./gradlew :$(SVC):bootRun --args='--spring.profiles.active=local'
