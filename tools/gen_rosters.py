#!/usr/bin/env python3
"""Generate android/app/src/main/assets/rosters.json from the five synthetic school workbooks.

Usage (the workbooks are untrusted data -- run in isolated mode and never execute them):

    python -I tools/gen_rosters.py --src C:\\Users\\user\\Downloads --out android/app/src/main/assets/rosters.json

Requires openpyxl (`pip install openpyxl`); the script exits with a clear message if it is missing.

What it does
  * README sheet   -> school name + type.
  * Attendance     -> which students are "current" in --year and in which form (the form comes from that
                      student's Attendance row for the year).
  * Students sheet -> gender.
  * One class per form ("Form 1" .. "Form 4", class_id e.g. SCH01-F1), learners in student_id order.
    (Earlier drafts split each form into streams A/B; the product owner chose a single stream.)
  * Learner names are GENERATED (the workbooks hold no names): deterministic, seeded by student_id,
    Kenyan-style first name + surname, gender-appropriate, unique across the whole asset (the device
    palm store rejects duplicate enrolment names). The asset says `name_simulated: true`.

Year choice: the brief asked for academic_year 2023, but in these workbooks 2023 only contains Form 4
(the data window is 2017-2023 and the intake stops in 2020, so no Form 1-3 learners exist in 2023).
2020 is the latest year with all four forms populated, so it is the default. Override with --year.
"""
import argparse
import collections
import glob
import hashlib
import json
import os
import sys

try:
    import openpyxl
except ImportError:  # pragma: no cover
    sys.exit("openpyxl is required: pip install openpyxl")

FEMALE_FIRST = [
    "Achieng", "Wanjiku", "Faith", "Grace", "Mercy", "Joyce", "Akinyi", "Njeri", "Wambui", "Chebet",
    "Atieno", "Nasimiyu", "Halima", "Amina", "Zawadi", "Neema", "Esther", "Naomi", "Lilian", "Beatrice",
    "Caroline", "Sharon", "Pauline", "Purity", "Ruth", "Rose", "Mary", "Jackline", "Winnie", "Doreen",
    "Cynthia", "Irene", "Mwanaisha", "Fatuma", "Nyambura", "Wangari", "Cherono", "Jepkosgei", "Auma", "Adhiambo",
    "Wairimu", "Muthoni", "Gladys", "Eunice", "Lucy", "Hellen", "Janet", "Damaris", "Teresia", "Millicent",
]
MALE_FIRST = [
    "Emmanuel", "Brian", "Dennis", "Peter", "Samuel", "Collins", "Kevin", "Victor", "Ian", "Felix",
    "Otieno", "Kamau", "Kiprop", "Kiptoo", "Mwangi", "Juma", "Hassan", "Abdi", "Ali", "Omondi",
    "Nelson", "Eric", "Allan", "Dancan", "Stephen", "Joseph", "John", "Isaac", "Elijah", "Daniel",
    "Wafula", "Barasa", "Kipchumba", "Kibet", "Kiplagat", "Mutua", "Musyoka", "Kioko", "Ochieng", "Odhiambo",
    "Gitau", "Karanja", "Macharia", "Wekesa", "Simiyu", "Mohamed", "Salim", "Duncan", "Patrick", "Martin",
]
SURNAMES = [
    "Odhiambo", "Chemweno", "Njoroge", "Kiptoo", "Nasimiyu", "Otieno", "Wambui", "Mwangi", "Chebet", "Kimani",
    "Atieno", "Barasa", "Kamau", "Githinji", "Ochieng", "Abdi", "Kiprop", "Wanyama", "Mutiso", "Mutua",
    "Kariuki", "Waweru", "Maina", "Kibet", "Rotich", "Koech", "Langat", "Cheruiyot", "Mukhwana", "Wekesa",
    "Juma", "Hussein", "Omar", "Mohamed", "Karimi", "Njuguna", "Gathoni", "Owino", "Onyango", "Wafula",
    "Nyongesa", "Ndung'u", "Kinyua", "Muriithi", "Ndegwa", "Okoth", "Mbugua", "Kilonzo", "Mwende", "Wangui",
]


def stable_int(*parts):
    return int.from_bytes(hashlib.sha256("|".join(parts).encode()).digest()[:8], "big")


def make_name(student_id, gender, used):
    firsts = FEMALE_FIRST if gender == "F" else MALE_FIRST
    h = stable_int("name", student_id)
    fi, si = h % len(firsts), (h // len(firsts)) % len(SURNAMES)
    for step in range(len(firsts) * len(SURNAMES)):
        name = f"{firsts[(fi + step) % len(firsts)]} {SURNAMES[(si + step * 7) % len(SURNAMES)]}"
        if name not in used:
            used.add(name)
            return name
    raise RuntimeError("name pool exhausted")


def rows(ws):
    it = ws.iter_rows(values_only=True)
    header = next(it)
    for r in it:
        yield dict(zip(header, r))


def load_school(path, year):
    wb = openpyxl.load_workbook(path, read_only=True, data_only=True)
    readme = {r[0]: r[1] for r in wb["README"].iter_rows(values_only=True) if r and r[0]}
    gender = {r["student_id"]: r["gender"] for r in rows(wb["Students"])}
    form_of = {}
    for r in rows(wb["Attendance"]):
        if r["academic_year"] == year:
            form_of[r["student_id"]] = int(r["form"])
    return readme, gender, form_of


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--src", required=True, help="folder holding SCH0*_v2.xlsx")
    ap.add_argument("--out", required=True)
    ap.add_argument("--year", type=int, default=2020)
    a = ap.parse_args()

    files = sorted(glob.glob(os.path.join(a.src, "SCH0*_v2.xlsx")))
    if not files:
        sys.exit(f"no SCH0*_v2.xlsx found in {a.src}")

    used, schools = set(), []
    for path in files:
        readme, gender, form_of = load_school(path, a.year)
        sid = readme["School ID"]
        by_form = collections.defaultdict(list)
        for student_id in sorted(form_of):
            by_form[form_of[student_id]].append(student_id)
        classes = []
        for form in sorted(by_form):
            members = by_form[form]
            classes.append({
                "class_id": f"{sid}-F{form}",
                "name": f"Form {form}",
                "form": form,
                "stream": "",
                # compact row: [student_id, gender, generated display name]
                "students": [[s, gender[s], make_name(s, gender[s], used)] for s in members],
            })
        schools.append({"school_id": sid, "name": readme["School"], "type": readme["Type"], "classes": classes})

    asset = {
        "version": 1,
        "name_simulated": True,
        "source_academic_year": a.year,
        "schools": schools,
    }
    os.makedirs(os.path.dirname(os.path.abspath(a.out)), exist_ok=True)
    with open(a.out, "w", encoding="utf-8") as f:
        json.dump(asset, f, ensure_ascii=False, separators=(",", ":"))
    total = sum(len(c["students"]) for s in schools for c in s["classes"])
    print(f"wrote {a.out}: {len(schools)} schools, {sum(len(s['classes']) for s in schools)} classes, "
          f"{total} students, {os.path.getsize(a.out)} bytes")


if __name__ == "__main__":
    main()
