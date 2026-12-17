"""Offline FP-01 experiments. Money is integer minor units, rates are basis points."""

import argparse
import csv
from dataclasses import dataclass
from decimal import Decimal, localcontext
from itertools import product
import json
from pathlib import Path
from tempfile import TemporaryDirectory

ROOT = Path(__file__).resolve().parent
TICKS_PER_DAY = 1200
PERIOD_DAYS = {"week": 7, "month": 15, "quarter": 45, "year": 180}
BP = 10_000


def calendar(day):
    """Day 1 closes [0,1200). Period labels refer to the day just completed."""
    labels = {name: (day - 1) // length + 1 for name, length in PERIOD_DAYS.items()}
    return {"day": day, "end_tick": day * TICKS_PER_DAY, **labels}


def integer(value, low=0, high=None):
    if type(value) is not int or value < low or (high is not None and value > high):
        raise ValueError(f"Invalid integer {value!r}, minimum {low}, maximum {high}")
    return value


def validate(config):
    days = integer(config["days"], 1)
    balances = config["initial_minor"]
    required = {"households", "firms", "owners"}
    if not required <= balances.keys() <= required | {"public"}:
        raise ValueError("Expected households, firms, owners and optionally public")
    for amount in balances.values():
        integer(amount)
    integer(config["wage_minor"])
    integer(config["unit_price_minor"], 1)
    integer(config["demand_units"])
    integer(config["income_bp"], 0, BP)
    integer(config["wealth_bp_B"], 0, BP)
    equity = config["equity_C"]
    integer(equity["day"], 1, days)
    integer(equity["amount_minor"], 0, balances["owners"])

    capacity = config["capacity_D"]
    integer(capacity["design"], 1)
    integer(capacity["grace_days"])
    addition = capacity["new_equipment"]
    integer(addition["day"], 1, days)
    integer(addition["design"])
    for key in ("decay_bp", "active_bp"):
        rates = capacity[key]
        if not isinstance(rates, list) or not rates or len(set(rates)) != len(rates):
            raise ValueError(f"{key} must contain distinct rates")
        for rate in rates:
            integer(rate, 1, BP - 1 if key == "decay_bp" else BP)
    schedule = capacity["utilization_bp_by_start_day"]
    if "1" not in schedule:
        raise ValueError("Missing utilization for day 1")
    for key, rate in schedule.items():
        if str(integer(int(key), 1, days)) != key:
            raise ValueError(f"Invalid schedule day {key}")
        integer(rate, 0, BP)


def cash_experiment(config, case):
    if case not in ("A", "B", "C"):
        raise ValueError(f"Unknown experiment {case}")
    balances = config["initial_minor"].copy()
    total = sum(balances.values())
    flows = []
    daily = []
    wealth_rate = config["wealth_bp_B"] if case == "B" else 0
    demand = config["demand_units"] * config["unit_price_minor"]
    equity = config["equity_C"]

    def transfer(kind, payer, payee, amount):
        if amount == 0:
            return
        if not 0 < amount <= balances[payer]:
            raise ValueError(f"Invalid {kind} transfer on day {day}")
        balances[payer] -= amount
        balances[payee] += amount
        if sum(balances.values()) != total:
            raise ArithmeticError(f"Money supply changed on day {day}")
        flows.append({"case": case, "day": day, "kind": kind, "payer": payer,
                      "payee": payee, "amount_minor": amount})

    for day in range(1, config["days"] + 1):
        opening = balances["households"]
        injection = 0
        if case == "C" and day == equity["day"]:
            injection = equity["amount_minor"]
            transfer("equity", "owners", "firms", injection)
        wage = min(config["wage_minor"], balances["firms"])
        transfer("paid_wage", "firms", "households", wage)
        budget = (wage * config["income_bp"] + opening * wealth_rate) // BP
        spending = min(budget, balances["households"], demand)
        transfer("consumption", "households", "firms", spending)
        daily.append({
            "case": case, **calendar(day), **balances, "total": sum(balances.values()),
            "wage": wage, "wage_gap": config["wage_minor"] - wage, "budget": budget,
            "spending": spending, "operating_net": spending - wage, "equity": injection,
        })
    return daily, flows


@dataclass
class Equipment:
    effective: Decimal
    idle_days: int = 0

    def advance(self, active, grace, decay_bp):
        if active:
            self.idle_days = max(0, self.idle_days - 1)
        else:
            self.idle_days += 1
            if self.idle_days > grace:
                self.effective *= Decimal(BP - decay_bp) / BP


def capacity_experiment(config):
    spec = config["capacity_D"]
    addition = spec["new_equipment"]
    schedule = spec["utilization_bp_by_start_day"]
    rows = []
    with localcontext() as context:
        context.prec = 32
        for decay, threshold in product(spec["decay_bp"], spec["active_bp"]):
            original = Equipment(Decimal(spec["design"]))
            extra = Equipment(Decimal(0))
            design = spec["design"]
            utilization = schedule["1"]
            for day in range(1, config["days"] + 1):
                utilization = schedule.get(str(day), utilization)
                if day == addition["day"]:
                    extra = Equipment(Decimal(addition["design"]))
                    design += addition["design"]
                available = original.effective + extra.effective
                output = available * utilization / BP
                active = utilization >= threshold
                original.advance(active, spec["grace_days"], decay)
                if day >= addition["day"]:
                    extra.advance(active, spec["grace_days"], decay)
                rows.append({
                    "decay_bp": decay, "active_bp": threshold, **calendar(day),
                    "utilization_bp": utilization, "active": int(active),
                    "idle_days_old": original.idle_days, "design": design,
                    "available": available, "output": output, "old_end": original.effective,
                    "new_end": extra.effective, "effective_end": original.effective + extra.effective,
                })
    return rows


def summarize(daily):
    last = daily[-1]
    gaps = [row["day"] for row in daily if row["wage_gap"]]
    return {
        "case": last["case"], "first_gap_day": gaps[0] if gaps else None,
        "gap_days": len(gaps), "min_firms": min(row["firms"] for row in daily),
        "end_firms": last["firms"], "end_households": last["households"],
        "end_owners": last["owners"], "total_wages": sum(row["wage"] for row in daily),
        "total_spending": sum(row["spending"] for row in daily),
        "total_equity": sum(row["equity"] for row in daily),
    }


def write_csv(path, rows, fields=None):
    with path.open("w", newline="", encoding="utf-8") as stream:
        writer = csv.DictWriter(stream, fieldnames=fields or list(rows[0]))
        writer.writeheader()
        writer.writerows(rows)


def run(config, destination, plot=False):
    validate(config)
    if destination.exists():
        raise FileExistsError(f"Choose a new results directory: {destination}")
    daily, flows, summary = [], [], []
    for case in ("A", "B", "C"):
        series, transfers = cash_experiment(config, case)
        daily.extend(series)
        flows.extend(transfers)
        summary.append(summarize(series))
    capacity = capacity_experiment(config)
    destination.parent.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(dir=destination.parent) as staging:
        folder = Path(staging)
        (folder / "inputs.json").write_text(json.dumps(config, indent=2), encoding="utf-8")
        write_csv(folder / "cash.csv", daily)
        write_csv(folder / "flows.csv", flows,
                  ["case", "day", "kind", "payer", "payee", "amount_minor"])
        write_csv(folder / "summary.csv", summary)
        write_csv(folder / "capacity.csv", capacity)
        if plot:
            from plot import draw
            draw(config, daily, capacity, folder / "experiments.png")
        folder.rename(destination)
    return summary


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--config", type=Path, default=ROOT / "scenarios.json")
    parser.add_argument("--out", type=Path, default=ROOT / "results" / "baseline")
    parser.add_argument("--plot", action="store_true", help="Also render a PNG using Matplotlib")
    args = parser.parse_args()
    try:
        inputs = json.loads(args.config.read_text(encoding="utf-8-sig"))
        for stats in run(inputs, args.out, args.plot):
            print(stats)
        print(args.out.resolve())
    except (OSError, ValueError, KeyError, TypeError, ImportError) as error:
        parser.error(str(error))
