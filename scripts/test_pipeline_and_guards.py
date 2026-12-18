#!/usr/bin/env python3
# ---
# title: scripts/test_pipeline_and_guards
# description: 'settlebook-was-batch의 pre-push 훅·PreToolUse 가드·Terraform 비용 가드레일·워크플로 계약을 검증하는 Python 단위 테스트'
# authors: [coralstay]
# license: Apache-2.0
# status: draft
# created_date: '2026-12-18'
# updated_date: '2026-12-18'
# ---
# [왜] CI/CD 워크플로·Terraform 가드레일·Model C 푸시/배포 잠금이 설정 회귀로 풀리지 않도록 자동 테스트로 고정해야 한다.
# [동작] guard_source_header_edit, .githooks/pre-push, infra/terraform/check_cost_guardrails, .github/workflows 계약을 단위 테스트한다.
# [확인] python3 -m unittest discover -s scripts -p "test_*.py" 로 검증한다.
# [한계] 실제 GitHub Actions 러너 실행 결과는 원격 PR 체크에서 최종 확인한다.
"""파이프라인 · 가드레일 · 푸시 잠금 계약 테스트."""

from __future__ import annotations

import importlib.machinery
import importlib.util
import sys
import unittest
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(REPO_ROOT / "scripts"))
sys.path.insert(0, str(REPO_ROOT / "infra" / "terraform"))

import check_cost_guardrails  # noqa: E402
import guard_source_header_edit as guard  # noqa: E402


def _load_pre_push_module():
    path = REPO_ROOT / ".githooks" / "pre-push"
    loader = importlib.machinery.SourceFileLoader("was_pre_push", str(path))
    spec = importlib.util.spec_from_loader(loader.name, loader)
    assert spec is not None
    mod = importlib.util.module_from_spec(spec)
    loader.exec_module(mod)
    return mod


class PipelineAndGuardContractTest(unittest.TestCase):
    def test_terraform_cost_guardrails_pass(self) -> None:
        violations = check_cost_guardrails.evaluate_terraform_dir(REPO_ROOT / "infra" / "terraform")
        self.assertEqual(violations, [], f"Terraform 비용 가드레일 위반: {violations}")

    def test_pre_push_blocks_https_and_main_and_forbidden_paths(self) -> None:
        pre_push = _load_pre_push_module()
        self.assertTrue(pre_push.is_ssh_remote_url("git@github.com:coralstay/settlebook-was-batch.git"))
        self.assertFalse(pre_push.is_ssh_remote_url("https://github.com/coralstay/settlebook-was-batch.git"))

        errs = pre_push.validate_push_entries(
            "https://github.com/coralstay/settlebook-was-batch.git",
            [("refs/heads/main", "a" * 40, "refs/heads/main", "0" * 40)],
        )
        self.assertEqual(len(errs), 2)

        blocked = pre_push.find_forbidden_paths(
            ["README.md", "infra/terraform/terraform.tfvars.example", "infra/terraform/prod.tfvars", "secret.pem", "x.bak"]
        )
        self.assertEqual(blocked, ["infra/terraform/prod.tfvars", "secret.pem", "x.bak"])

    def test_agent_guard_blocks_bypass_and_prod_deploy(self) -> None:
        self.assertIsNotNone(guard.check_command("git commit --no-verify -m x"))
        self.assertIsNotNone(guard.check_command("git push --no-verify origin feat/x"))
        self.assertIsNotNone(guard.check_command("git push https://github.com/coralstay/settlebook-was-batch.git feat/x"))
        self.assertIsNotNone(guard.check_command("git push origin HEAD:main"))
        self.assertIsNotNone(guard.check_command("gh workflow run deploy-cloudrun.yml -f deploy_env=prod"))
        self.assertIsNone(guard.check_command("git push origin feat/was-batch-init"))
        self.assertIsNone(guard.check_command("gh workflow run deploy-cloudrun.yml -f deploy_env=dev"))

    def test_workflows_enforce_sqlfluff_and_production_environment_gate(self) -> None:
        ci_text = (REPO_ROOT / ".github" / "workflows" / "ci.yml").read_text(encoding="utf-8")
        deploy_text = (REPO_ROOT / ".github" / "workflows" / "deploy-cloudrun.yml").read_text(encoding="utf-8")
        self.assertIn("sqlfluff lint", ci_text)
        self.assertIn("gradlew check", ci_text)
        self.assertIn("check_cost_guardrails.py", ci_text)
        self.assertIn("environment:", deploy_text)
        self.assertIn("production", deploy_text)
        self.assertIn("settlebook-batch-jpa-first", deploy_text)
        self.assertIn("settlebook-batch-schema-first-db", deploy_text)
        self.assertIn("settlebook-daily-comparison-workflow", deploy_text)


if __name__ == "__main__":
    unittest.main()
