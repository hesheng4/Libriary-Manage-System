# -*- coding: utf-8 -*-
import json, os, re
from openpyxl import load_workbook

path = "docs/需求分析表.xlsx"
wbv = load_workbook(path, data_only=True)
wbf = load_workbook(path, data_only=False)
res = {"sheets": wbv.sheetnames, "dims": {}, "formulas": {}, "errors": [], "kpi": [], "md": {}}
for name in wbv.sheetnames:
    ws = wbv[name]
    res["dims"][name] = [ws.max_row, ws.max_column]
    res["formulas"][name] = sum(1 for row in wbf[name].iter_rows() for c in row if isinstance(c.value, str) and c.value.startswith("="))
    for row in ws.iter_rows():
        for c in row:
            if isinstance(c.value, str) and c.value.startswith("#"):
                res["errors"].append([name, c.coordinate, c.value])
ws = wbv["07-统计汇总"]
res["kpi"] = [ws.cell(row=4, column=i).value for i in range(1, 9)]
res["prio_total"] = [ws.cell(row=11, column=i).value for i in range(1, 4)]
res["status_total"] = [ws.cell(row=18, column=i).value for i in range(1, 4)]
mdp = "docs/需求分析表.md"
txt = open(mdp, encoding="utf-8").read()
res["md"] = {"bytes": len(txt.encode("utf-8")), "lines": txt.count("\n") + 1, "tables": txt.count("|---"), "has_modules": "M10 平台支撑" in txt, "has_fr84": "FR-084" in txt}
print(json.dumps(res, ensure_ascii=True))
