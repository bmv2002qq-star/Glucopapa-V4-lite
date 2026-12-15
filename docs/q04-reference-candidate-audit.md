# Q04 reference catalog intake: initial source comparison

Review date: 2026-12-15. This is a provenance audit, not a dataset, app fixture, medicine recommendation, or approval to import a card. No entries below are included in the APK. Manufacturer and retailer pages can share an upstream database; corroboration is not the same as an independently read package label.

| Candidate | Manufacturer / second source | Outcome |
| --- | --- | --- |
| Bellakt ready-to-eat oatmeal, 3%, 150 g | [Manufacturer](https://bellakt.ru/products/milk_products/kashi_gotovye/kasha-molochnaya-ovsyanaya-3/) · [Retail specification](https://clever.by/vitebsk/gippo-delivery/8895760-kasha-mol-bellakt-ovsyanaya-term-3-150g/) | Food name, basis, fat, protein, carbohydrate and kcal agree. Highest-priority candidate; the exact current packaging identifier and label have not been checked. |
| Bellakt ready-to-eat rice porridge, 3%, 150 g | [Manufacturer](https://bellakt.ru/products/milk_products/kashi_gotovye/kasha-molochnaya-risovaya-3/) · [Retail specification](https://clever.by/minsk/gippo-delivery/32379191-kasha-mol-bellakt-risovaya-term-3-150g-p-st/) | Macronutrients agree; energy is reported at different precision. Do not silently reconcile or average. |
| Bellakt ready-to-eat buckwheat porridge, 3%, 150 g | [Manufacturer](https://bellakt.ru/products/milk_products/kashi_gotovye/kasha-molochnaya-grechnevaya-poleznyy-zavtrak-3/) · [Gomel retail specification](https://clever.by/gomel/gippo-delivery/32361732-kasha-mol-bellakt-poleznyy-zavtrak-grechnevaya-3-150g-p-st/) | The carbohydrate values disagree for the claimed same item. Excluded pending the exact current package label. |

Admit a reference item only after the exact variant and basis are matched to the package (or an authoritative current specification with the same verified product identifier), discrepancies resolved, and reuse rights checked. Record the sources and date separately from the user-entered catalog. Do not infer ingredients or allergens from matching macros, fill an unknown value with zero, or convert values per 100 g into values per 100 ml. Do not reuse the historical HTML catalog as evidence.
