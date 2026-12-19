# ---
# title: Makefile
# description: 'pg-orm-boundary-lab 로컬 검증(SQLFluff, V5 통계 테스트, 6축 PostgreSQL 18 스모크, $0.00/월 가드, 훅 등록) 진입점'
# authors: [coralstay]
# license: Apache-2.0
# status: draft
# created_date: '2026-12-18'
# updated_date: '2026-12-18'
# ---

.PHONY: hooks sql-lint stats-test guard-test cost-guard test check lint deploy-status docsync-sync docsync-check

hooks:
	git config core.hooksPath .githooks
	chmod +x .githooks/pre-commit .githooks/pre-push

sql-lint:
	~/githubs/bin/sqlfluff lint --disable-progress-bar backend/benchmark-runner/src/main/resources/sql

stats-test:
	python3 -m unittest discover -s analysis -p "test_*.py" -v

guard-test:
	python3 -m unittest discover -s scripts -p "test_*.py" -v

cost-guard:
	python3 infra/terraform/check_cost_guardrails.py

test:
	cd backend && ./gradlew test --no-daemon

check: sql-lint stats-test guard-test cost-guard
	cd backend && ./gradlew check bootJar --no-daemon

lint: sql-lint stats-test guard-test cost-guard
	~/githubs/bin/source-header lint --strict

deploy-status:
	python3 scripts/check_deploy_status.py

docsync-sync:
	~/githubs/bin/docsync sync .

docsync-check:
	~/githubs/bin/docsync check . --strict
