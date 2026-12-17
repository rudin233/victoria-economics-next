import csv
from decimal import Decimal
from itertools import groupby
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

from simulate import ROOT, calendar, capacity_experiment, cash_experiment, run, summarize, validate


class ModelTests(unittest.TestCase):
    def setUp(self):
        self.config = json.loads((ROOT / "scenarios.json").read_text(encoding="utf-8"))

    def test_calendar_closing_boundaries(self):
        for period, duration in [("week", 7), ("month", 15), ("quarter", 45), ("year", 180)]:
            self.assertEqual(calendar(duration)[period], 1)
            self.assertEqual(calendar(duration + 1)[period], 2)
        self.assertEqual(calendar(180)["end_tick"], 216000)

    def test_replay_all_flows_against_daily_balances(self):
        for case in "ABC":
            daily, flows = cash_experiment(self.config, case)
            balances = self.config["initial_minor"].copy()
            for row in daily:
                for entry in flows:
                    if entry["day"] != row["day"]:
                        continue
                    amount = entry["amount_minor"]
                    self.assertGreater(amount, 0)
                    self.assertGreaterEqual(balances[entry["payer"]], amount)
                    balances[entry["payer"]] -= amount
                    balances[entry["payee"]] += amount
                self.assertEqual(balances, {key: row[key] for key in balances})
                self.assertEqual(row["total"], 200000)

    def test_fixed_spending_and_injection_timing(self):
        a, _ = cash_experiment(self.config, "A")
        c, flows = cash_experiment(self.config, "C")
        for i in range(46):
            self.assertEqual(a[i]["firms"], 100000 - 2000 * (i + 1))
        self.assertEqual(summarize(a)["first_gap_day"], 47)
        self.assertEqual(summarize(c)["first_gap_day"], 77)
        self.assertEqual([f["day"] for f in flows if f["kind"] == "equity"], [30])
        self.assertEqual(c[29]["operating_net"], -2000)
        self.assertEqual(c[29]["firms"] - a[29]["firms"], 60000)
        self.assertEqual(c[-1]["owners"], 40000)
        self.assertEqual(a[-1]["firms"], c[-1]["firms"])

    def test_wealth_recursion_and_rounding(self):
        rows, _ = cash_experiment(self.config, "B")
        savings = 0
        for row in rows:
            savings += 2000 - savings // 10
            self.assertEqual(row["households"], savings)
            self.assertEqual(row["wage_gap"], 0)
        self.assertLess(rows[76]["households"], 20000)
        self.assertEqual(rows[77]["households"], 20000)
        self.assertEqual(rows[-1]["firms"], 80000)

    def test_income_is_paid_cash_and_not_target(self):
        self.config["initial_minor"]["firms"] = 9
        rows, _ = cash_experiment(self.config, "A")
        self.assertEqual(rows[0]["wage"], 9)
        self.assertEqual(rows[0]["wage_gap"], 9991)
        self.assertEqual(rows[0]["spending"], 7)
        self.assertEqual(rows[0]["households"], 2)

    def test_demand_cap_and_optional_public_sector(self):
        del self.config["initial_minor"]["public"]
        self.config["demand_units"] = 1
        rows, _ = cash_experiment(self.config, "B")
        self.assertEqual(rows[0]["spending"], 100)
        self.assertEqual(rows[0]["households"], 9900)
        self.assertNotIn("public", rows[0])
        self.assertIsNotNone(summarize(rows)["first_gap_day"])

    def test_equity_funding_and_invalid_parameters(self):
        self.config["equity_C"]["amount_minor"] = 100001
        with self.assertRaises(ValueError):
            validate(self.config)
        self.config["equity_C"]["amount_minor"] = 0
        for key, value in [("income_bp", 10001), ("wage_minor", 3.5), ("wage_minor", -1)]:
            with self.subTest(key=key, value=value), self.assertRaises(ValueError):
                validate({**self.config, key: value})
        self.config["capacity_D"]["active_bp"] = [0]
        with self.assertRaises(ValueError):
            validate(self.config)

    def test_grace_decay_and_new_equipment(self):
        rows = capacity_experiment(self.config)
        self.assertEqual(len(rows), 720)
        for (rate, threshold), series in groupby(rows, lambda r: (r["decay_bp"], r["active_bp"])):
            days = list(series)
            self.assertEqual(days[26]["old_end"], 100)
            self.assertEqual(days[27]["old_end"], 100 - Decimal(rate) / 100)
            self.assertLess(days[42]["old_end"], days[41]["old_end"])
            exponent = 45 if threshold == 1000 else 75
            expected = 100 * (1 - rate / 10000) ** exponent
            self.assertAlmostEqual(float(days[-1]["old_end"]), expected)
            self.assertEqual(days[101]["old_end"], days[-1]["old_end"])
            self.assertEqual(days[101]["new_end"], 0)
            self.assertEqual(days[102]["new_end"], 40)
            for row in days:
                self.assertLessEqual(row["output"], row["available"])
                self.assertLessEqual(row["available"], row["design"])

    def test_one_active_day_does_not_reset_idle_history(self):
        spec = self.config["capacity_D"]
        spec["utilization_bp_by_start_day"] = {"1": 0, "21": 1000, "22": 0}
        rows = capacity_experiment(self.config)
        self.assertEqual(rows[20]["active"], 1)
        self.assertEqual(rows[20]["idle_days_old"], 19)
        self.assertEqual(rows[20]["old_end"], rows[19]["old_end"])
        self.assertLess(rows[21]["old_end"], rows[20]["old_end"])

    def test_reproducible_exports_and_existing_directory_protection(self):
        with TemporaryDirectory() as tmp:
            first = Path(tmp) / "first"
            second = Path(tmp) / "second"
            run(self.config, first)
            run(self.config, second)
            for name in ("cash.csv", "capacity.csv", "flows.csv", "summary.csv", "inputs.json"):
                self.assertEqual((first / name).read_bytes(), (second / name).read_bytes())
            with (first / "cash.csv").open(encoding="utf-8") as stream:
                self.assertEqual(len(list(csv.DictReader(stream))), 540)
            with self.assertRaises(FileExistsError):
                run(self.config, first)

    def test_zero_transfers_still_exports_header(self):
        self.config["wage_minor"] = 0
        self.config["equity_C"]["amount_minor"] = 0
        with TemporaryDirectory() as tmp:
            folder = Path(tmp) / "zero"
            run(self.config, folder)
            lines = (folder / "flows.csv").read_text(encoding="utf-8").splitlines()
            self.assertEqual(lines, ["case,day,kind,payer,payee,amount_minor"])
