"""Optional offline plots. Import only when the user requests --plot."""

from itertools import groupby

from matplotlib.figure import Figure
from matplotlib import font_manager, rc_context


def draw(config, daily, capacity, path):
    fonts = {f.name for f in font_manager.fontManager.ttflist}
    preferred = ["Microsoft YaHei", "Noto Sans CJK SC", "SimHei", "PingFang SC"]
    font = next((name for name in preferred if name in fonts), None)
    labels = (["企业期末现金（币）", "居民实收工资（币／日）", "旧设备剩余有效产能", "新增设备与模拟产量"]
              if font else ["Firm cash (units)", "Wages paid per day (units)",
                            "Remaining capacity of original equipment", "Equipment addition and output"])
    legend = ["设计产能", "有效产能", "模拟产量"] if font else ["Design", "Effective", "Output"]
    colors = ["#16679a", "#008267", "#c15a1a", "#794597"]
    with rc_context({"font.family": font or "DejaVu Sans", "font.size": 10}):
        figure = Figure(figsize=(13, 8), layout="constrained")
        axes = figure.subplots(2, 2).flatten()
        figure.suptitle("FP-01   /   封闭货币流与闲置产能实验    ·    仅用测试参数" if font
                        else "FP-01   /   Closed cash flows and idle capacity   ·   Test inputs only",
                        fontsize=16, color="#152f48")
        for axis, title in zip(axes, labels):
            axis.set_title(title, loc="left", color="#152f48", pad=10)
            axis.set_xlabel("经济日" if font else "Economic day")
            axis.set_xlim(0, config["days"])
            axis.spines[["top", "right"]].set_visible(False)
            axis.grid(axis="y", color="#dce5ed")
        cases = (["A  工资比例", "B  加入财富", "C  一次注资"] if font
                 else ["A  Income", "B  With savings", "C  Equity"])
        for case, name, color, style in zip("ABC", cases, colors, ["-", "--", ":"]):
            rows = [row for row in daily if row["case"] == case]
            days = [row["day"] for row in rows]
            for axis, field in zip(axes[:2], ("firms", "wage")):
                axis.step(days, [row[field] / 100 for row in rows], where="post",
                          label=name, color=color, linewidth=2.4, linestyle=style)
        axes[0].axvline(config["equity_C"]["day"], color=colors[2], alpha=0.4)
        groups = groupby(capacity, key=lambda row: (row["decay_bp"], row["active_bp"]))
        for index, ((rate, threshold), group) in enumerate(groups):
            rows = list(group)
            days = [row["day"] for row in rows]
            label = f"{rate / 100:g}% / {threshold / 100:g}%"
            axes[2].plot(days, [row["old_end"] for row in rows], label=label,
                         color=colors[index % len(colors)], linestyle="--" if index % 2 else "-")
            if index == 0:
                axes[3].set_title(labels[3] + "   ·   " + label, loc="left")
                for field, name, color in zip(("design", "effective_end", "output"), legend, colors):
                    axes[3].step(days, [row[field] for row in rows], where="post",
                                 label=name, color=color, linewidth=2)
        axes[3].axvline(config["capacity_D"]["new_equipment"]["day"], color="#657486", alpha=0.5)
        for index, axis in enumerate(axes):
            ceiling = max(1, axis.get_ylim()[1])
            axis.set_ylim(0, ceiling * (1.32 if index == 2 else 1.2))
            heading = None
            if index == 2:
                heading = "日衰退率 / 开工门槛" if font else "Daily decay / activity threshold"
            axis.legend(title=heading, loc="upper right", frameon=False, fontsize=9, ncol=2)
        figure.savefig(path, dpi=140)
