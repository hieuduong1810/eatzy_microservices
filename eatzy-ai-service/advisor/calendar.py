from datetime import date, timedelta

from . import events

HOLIDAYS = {date(2026, 9, 1), date(2026, 9, 2), date(2026, 10, 20), date(2026, 11, 20), date(2026, 12, 24), date(2026, 12, 25),
            date(2027, 1, 1)}
SHOPPING = {date(2026, 11, 11), date(2026, 12, 12)}
LUNAR_FIRST = {date(2026, 9, 11), date(2026, 10, 10), date(2026, 11, 9), date(2026, 12, 9)}
LUNAR_FULL = {date(2026, 9, 26), date(2026, 10, 26), date(2026, 11, 24), date(2026, 12, 24)}
EXAM = [(date(2026, 10, 26), date(2026, 11, 1)), (date(2026, 12, 1), date(2026, 12, 7))]


def features(d: date) -> dict:
    return dict(dow=d.weekday(), dom=d.day, is_holiday=int(d in HOLIDAYS), is_shopping=int(d in SHOPPING), is_lunar=int(d in LUNAR_FIRST or d in LUNAR_FULL),
                is_exam=int(any(a <= d <= b for a, b in EXAM)), early_month=int(d.day <= 5), match_imp=events.match_importance(d))


def daterange(a: date, b: date):
    while a <= b:
        yield a
        a += timedelta(days=1)
