# Q04 public-source provenance sample (not an app catalogue)
Checked 17 December 2026. This note tracks a source candidate only. It neither replaces the agreed Q04 catalogue/menu nor adds food data, allergen decisions, or care calculations to the app.

- [USDA FoodData Central downloads](https://fdc.nal.usda.gov/download-datasets/): Foundation Foods, release October 2026, JSON.
- [Exact official ZIP](https://fdc.nal.usda.gov/fdc-datasets/FoodData_Central_foundation_food_json_2026-10-29.zip): 696866 bytes, SHA-256 `dd414cc9f1a132626bad354ef6655972c78b44aff14f16114dc899708663c579`.
- [USDA licensing/attribution](https://fdc.nal.usda.gov/): CC0 1.0, source attribution requested.
- [Foundation Foods data documentation](https://fdc.nal.usda.gov/Foundation_Foods_Documentation/): amounts are referenced per 100 g edible portion, not per 100 ml or a whole fruit. A reported zero with a positive limit of quantification represents a censored result, not a measured zero. An absent value is unknown. This is not an allergen source.

These exact Foundation record IDs, descriptions, and publication dates were matched in the release bytes:

| USDA ID | Exact source description | Record publication date |
|---|---|---|
| [1750340](https://fdc.nal.usda.gov/food-details/1750340/nutrients) | Apples, fuji, with skin, raw | 2020-10-30 |
| [1105314](https://fdc.nal.usda.gov/food-details/1105314/nutrients) | Bananas, ripe and slightly ripe, raw | 2020-04-01 |
| [1105073](https://fdc.nal.usda.gov/food-details/1105073/nutrients) | Bananas, overripe, raw | 2020-04-01 |

The dataset release date and record publication date are distinct. Do not merge banana entries, substitute this apple for a generic apple or a brand, or turn reference-only values into validated local nutrition. Before any reuse, obtain an exact applicable match to the agreed catalogue item, retain the source record revision, basis and units, preserve quantified/unknown distinctions, and review the proposed use separately. No nutrient values are published in this note.
