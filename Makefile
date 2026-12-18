# ---
# title: Makefile
# description: 'settlebook-was-batch 로컬 검증(SQLFluff, Gradle check, Terraform 비용 가드, 훅 등록, 라이브 상태 점검) 진입점'
# authors: [coralstay]
# license: Apache-2.0
# status: draft
# created_date: '2026-12-18'
# updated_date: '2026-12-18'
# ---

.PHONY: hooks sql-lint test check guard-test cost-guard lint deploy-status

hooks:
	git config core.hooksPath .githooks
	chmod +x .githooks/pre-commit .githooks/pre-push

sql-lint:
	~/githubs/bin/sqlfluff lint --disable-progress-bar backend/jpa-first/src/main/resources/db/migration backend/schema-first-db/src/main/resources/db/migration backend/schema-first-db/src/main/resources/sql

test:
	cd backend && ./gradlew test --no-daemon

check: sql-lint guard-test cost-guard
	cd backend && ./gradlew check bootJar --no-daemon

guard-test:
	python3 -m unittest discover -s scripts -p "test_*.py" -v

cost-guard:
	python3 infra/terraform/check_cost_guardrails.py

lint: sql-lint cost-guard guard-test
	~/githubs/bin/source-header lint --strict

deploy-status:
	python3 scripts/check_deploy_status.py
