# Time Input in JHelioviewer

All time input and display in JHelioviewer is strictly **UTC**, regardless of
your system timezone. The same parser is used by time fields, state files,
API/SAMP requests (`startTime`, `endTime`), and timeline ranges.

Input is case-insensitive. Relative expressions are rounded to the nearest
second. If an input is not recognized, time fields keep their previous value
and request fields fall back to their default range.

## Absolute Dates (UTC)

Absolute timestamps are parsed by SPICE and cover standard astronomical and
calendar formats:

| Format | Examples |
| --- | --- |
| ISO-8601 | `2024-05-08`, `2024-05-08T12:00:00`, `2024-05-08 12:00:00` |
| Day of year | `2024-129`, `2024-129T12:00:00` |
| Calendar date | `2024 May 08`, `2024 May 08 14:30:00`, `2024/05/08 14:30` |
| Julian date | `JD 2451545.0` |

## Relative Anchors (UTC)

Without an explicit time of day, date anchors keep the current UTC time of day
(so `startTime: "yesterday"`, `endTime: "today"` selects the last 24 hours).
`tonight` defaults to `20:00:00` UTC.

| Expression | Meaning |
| --- | --- |
| `now`, `today` | Current UTC time |
| `yesterday`, `tomorrow` | −1 day / +1 day |
| `tonight` | Today at `20:00:00` UTC |
| `day before yesterday`, `the day before yesterday` | −2 days |
| `day after tomorrow`, `the day after tomorrow` | +2 days |
| `last` / `past` / `previous` / `prev` `<unit>` | −1 unit (`last week`, `last month`, `last year`, `last hour`) |
| `next` / `coming` / `following` `<unit>` | +1 unit (`next day`, `next week`, `next month`) |
| `this <unit>` | Current UTC time (`this week`, `this day`) |
| `last <weekday>` | Most recent strictly earlier weekday (`last monday`, `last mon`) |
| `next <weekday>` | Next strictly later weekday (`next friday`) |
| `this <weekday>` | Today if it matches, otherwise the next occurrence (`this sunday`) |

Weekdays accept full names and abbreviations: `monday`/`mon`, `tuesday`/`tue`/`tues`,
`wednesday`/`wed`, `thursday`/`thu`/`thur`/`thurs`, `friday`/`fri`,
`saturday`/`sat`, `sunday`/`sun`.

Calendar units clamp at month ends and leap days in UTC (for example, `last month`
on March 31 gives February 28/29; `last year` on February 29 gives February 28).

## Time of Day (UTC)

A UTC time of day can be attached to any date anchor (`today`, `yesterday`,
`tomorrow`, `tonight`, `day before yesterday`, `day after tomorrow`,
`this`/`last`/`next` weekday or day/week/month/year), or entered on its own to
refer to today's UTC date:

- **24-hour:** `12:00`, `14:30:45`, `8:05:09`
- **12-hour:** `6pm`, `6:30 am`, `12am` (`00:00`), `12pm` (`12:00`)
- **Named:** `noon` (`12:00:00`), `midnight` (`00:00:00`)
- **With an anchor:** `yesterday at 12:00`, `yesterday 6pm`, `today at midnight`,
  `last monday at 09:00`, `noon yesterday`, `12:00 on last monday`
- **Optional suffix:** a single trailing `UTC`, `GMT`, or `Z` is accepted
  (`yesterday 12:00 UTC`, `14:30Z`, `now utc`).

## Relative Offsets

Offsets combine one or more `<quantity> <unit>` terms (separated by spaces,
commas, or `and`) with a direction:

| Pattern | Examples |
| --- | --- |
| `<duration> ago` / `earlier` / `before now` | `one year ago`, `two weeks ago`, `sixty minutes ago`, `2h30m ago` |
| `<duration> from now` / `later` / `hence` / `ahead` | `3 days from now`, `2 hours later`, `1 week hence` |
| `in <duration>` | `in 30 minutes`, `in an hour`, `in half an hour` |
| `past` / `last` / `previous` / `prev <duration>` | `past 24 hours`, `last 2 weeks`, `prev 6h` |
| `next` / `coming` / `following <duration>` | `next 3 days`, `coming 2 hours` |
| `<duration> before` / `after <anchor>` | `2 hours before yesterday`, `1 hour before yesterday at 12:00`, `30 minutes after noon`, `2 hours before midnight` |
| Date-unit offset + time of day | `2 days ago at 12:00`, `one week ago at noon` |

Supported quantities:

- **Numbers and decimals:** `2`, `24`, `1.5`, `0.25`
- **English words:** `zero` through `nineteen hundred ninety-nine`, hyphenated or
  spaced (`twenty-four hours ago`, `one hundred and twenty minutes ago`)
- **Articles and fractions:** `a` / `an` (`an hour ago`), `a couple [of]`
  (`a couple of hours ago`), `half [of] [a|an]` (`half an hour ago`),
  `quarter [of] [a|an]` (`quarter of an hour ago`), and `and a half`
  (`one and a half hours ago`, `an hour and a half ago`, `2 and a half days ago`)
- **Compound durations:** `2 hours and 30 minutes ago`,
  `1 day, 2 hours and 30 minutes ago`, `1 day and a half hour ago`

## Compact Shorthand

A leading `-` or `+` followed by one or more `<quantity><unit>` pairs shifts
relative to the current UTC time:

```text
-2h    -3d    +30m    -1w2d    -2h30m    -1.5h    -1y6mo    +2 hours
```

## Units

| Unit | Accepted forms | Fractional values |
| --- | --- | --- |
| Second | `s`, `sec`, `secs`, `second`, `seconds` | Supported |
| Minute | `m`, `min`, `mins`, `minute`, `minutes` | Supported |
| Hour | `h`, `hr`, `hrs`, `hour`, `hours` | Supported |
| Day | `d`, `day`, `days` | Supported |
| Week | `w`, `wk`, `wks`, `week`, `weeks` | Supported |
| Month | `mo`, `mos`, `month`, `months` | Integer only (`mon` means Monday) |
| Year | `y`, `yr`, `yrs`, `year`, `years` | Integers and whole-month fractions (`0.25`, `0.5`, `1.5`) |

## Not Accepted

The following are intentionally rejected rather than guessed:

- Non-UTC timezone abbreviations (`yesterday 12:00 EST`, `12:00 PST`)
- Yearless calendar dates (`May 8`, `December 25`)
- Bare weekdays without `this`/`last`/`next` (`Monday`, `Sun`)
- Bare numbers without a unit, colon, or `am`/`pm` (`42`, `yesterday at 5`)
- Holidays and free-form prose sentences
