#!/usr/bin/env python3
# ---
# title: scripts/test_pipeline_and_guards
# description: 'pg-orm-boundary-lab V5 파이프라인·Model C 푸시 잠금·$0.00/월 FinOps 가드·임시 VM 실행기·1계층 오케스트레이터 단위 테스트'
# authors: [coralstay]
# license: Apache-2.0
# status: draft
# created_date: '2026-12-18'
# updated_date: '2026-12-19'
# ---
# [왜] CI/CD 워크플로·$0.00/월 Terraform 가드·임시 VM 안전 설정·호스트 veth tc netem·콜드 게이트 계약이 회귀하지 않도록 자동 테스트로 고정해야 한다.
# [동작] check_cost_guardrails, launch_ephemeral_bench_vm, run_tier1_campaign, guard_source_header_edit, .githooks/pre-push, .github/workflows 계약을 단위 검증한다.
# [확인] python3 -m unittest discover -s scripts -p "test_*.py" -v 로 실행한다.
# [한계] 실제 GitHub Actions 러너 실행 결과는 원격 Pull Request 체크에서 최종 확인한다.
"""pg-orm-boundary-lab 파이프라인 · 가드레일 · 임시 VM · 오케스트레이터 계약 테스트."""

from __future__ import annotations

import importlib.machinery
import importlib.util
import sys
import unittest
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(REPO_ROOT / "scripts"))
sys.path.insert(0, str(REPO_ROOT / "infra" / "terraform"))
sys.path.insert(0, str(REPO_ROOT / "infra" / "scripts"))

import check_cost_guardrails  # noqa: E402
import guard_source_header_edit as guard  # noqa: E402
import launch_ephemeral_bench_vm as launcher  # noqa: E402
import run_tier1_campaign as campaign  # noqa: E402


def _load_pre_push_module():
    path = REPO_ROOT / ".githooks" / "pre-push"
    loader = importlib.machinery.SourceFileLoader("lab_pre_push", str(path))
    spec = importlib.util.spec_from_loader(loader.name, loader)
    assert spec is not None
    mod = importlib.util.module_from_spec(spec)
    loader.exec_module(mod)
    return mod


class PipelineAndGuardContractTest(unittest.TestCase):
    def test_terraform_zero_standing_cost_guardrails_pass(self) -> None:
        violations = check_cost_guardrails.evaluate_terraform_dir(REPO_ROOT / "infra" / "terraform")
        self.assertEqual(violations, [], f"Terraform V5 비용 가드레일 위반: {violations}")

    def test_ephemeral_vm_launcher_enforces_v5_gce_patches(self) -> None:
        cmd = launcher.build_gcloud_create_command("vm1", "asia-northeast3-a", "main", "/tmp/startup.sh")
        self.assertEqual(cmd.count("--local-ssd=interface=NVME"), 2)
        self.assertIn("--threads-per-core=1", cmd)
        self.assertIn("--max-run-duration=7200s", cmd)
        self.assertIn("--instance-termination-action=DELETE", cmd)
        self.assertIn("--boot-disk-auto-delete", cmd)
        script = launcher.build_startup_script("EXP-01,EXP-06", "main", launcher.RESULTS_BUCKET)
        self.assertNotIn("shutdown -P", script)
        self.assertIn("gcloud compute instances delete", script)
        self.assertIn("modprobe sch_netem cls_u32", script)

    def test_tier1_host_veth_netem_proc_net_dev_and_exp04_cold_gate(self) -> None:
        cmds = campaign.build_host_veth_netem_commands("veth1234", "172.28.0.10", 1.0, 5432)
        self.assertEqual(len(cmds), 4)
        self.assertIn("1.0ms", cmds[2])
        self.assertIn("5432", cmds[3])

        sample_net_dev = (
            "Inter-|   Receive |  Transmit\n"
            " face |bytes packets errs drop fifo frame compressed multicast|bytes packets errs drop fifo colls carrier compressed\n"
            "  eth0: 1234567 100 0 0 0 0 0 0 7654321 90 0 0 0 0 0 0\n"
        )
        rx, tx = campaign.parse_proc_net_dev(sample_net_dev, "eth0")
        self.assertEqual((rx, tx), (1234567, 7654321))

        io_stat = "259:0 rbytes=120000000 wbytes=4096 rios=100 wios=1\n8:0 rbytes=500 wbytes=0\n"
        self.assertEqual(campaign.parse_cgroup_io_stat_device(io_stat, "259:0"), (120000000, 4096))

        ok, _ = campaign.evaluate_exp04_cold_gate(0.0, 90_000_000, 100_000_000)
        self.assertTrue(ok)
        bad_vmtouch, _ = campaign.evaluate_exp04_cold_gate(0.5, 90_000_000, 100_000_000)
        self.assertFalse(bad_vmtouch)
        bad_rbytes, _ = campaign.evaluate_exp04_cold_gate(0.0, 50_000_000, 100_000_000)
        self.assertFalse(bad_rbytes)

    def test_pre_push_blocks_https_and_main_and_forbidden_paths(self) -> None:
        pre_push = _load_pre_push_module()
        self.assertTrue(pre_push.is_ssh_remote_url("git@github.com:coralstay/pg-orm-boundary-lab.git"))
        self.assertFalse(pre_push.is_ssh_remote_url("https://github.com/coralstay/pg-orm-boundary-lab.git"))
        errs = pre_push.validate_push_entries(
            "https://github.com/coralstay/pg-orm-boundary-lab.git",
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
        self.assertIsNotNone(guard.check_command("git push https://github.com/coralstay/pg-orm-boundary-lab.git feat/x"))
        self.assertIsNotNone(guard.check_command("git push origin HEAD:main"))
        self.assertIsNone(guard.check_command("git push origin feat/v5-six-axis-boundary-lab"))

    def test_workflows_enforce_sqlfluff_stats_and_cost_guard(self) -> None:
        ci_text = (REPO_ROOT / ".github" / "workflows" / "ci.yml").read_text(encoding="utf-8")
        self.assertIn("sqlfluff lint", ci_text)
        self.assertIn("gradlew check", ci_text)
        self.assertIn("check_cost_guardrails.py", ci_text)
        self.assertIn("discover -s analysis", ci_text)


if __name__ == "__main__":
    unittest.main()
