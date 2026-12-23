# SimpleJim roadmap

Keep the default flow short: pick a lift, tap in a set, repeat when useful, and save once. New capabilities should not force extra forms onto this flow.

| Slice | Scope | Not included in the current app |
| --- | --- | --- |
| 1. Cardio inputs and history | The local preview adds treadmill, stair machine, outdoor run and outdoor walk as manual activity types. Use duration plus appropriate fields: distance and incline where relevant, or floors for StairMaster. Validate units and show what was entered before deriving pace or speed. | No tracking permissions, sensor imports, metabolic estimates, or comparisons across incompatible units. |
| 2. Personal records and strength charts | Keep concise PR and estimated 1RM progress visible in the relevant exercise view, with full charts accessible without leaving the logging flow. Separate heaviest set, rep PRs, and estimated 1RM; name the estimate formula and say when the estimate is unreliable. | [Read-only exercise history](strength-history.md) includes a compact chart of observed load and provisional estimates for up to 12 sessions; logged singles and the full session trend are available in text. No rep-specific PR system, interactive chart controls, or always-visible indicators yet. |
| 3. Bodyweight tracking and strength ratios | The optional profile stores current bodyweight. Eligible manual comparisons support lift weight divided by bodyweight in the same units. | No dated bodyweight history. |
| 4. Benchmarks and motivating progress | The [strength dashboard](strength-history.md#strength-dashboard) compares six groups across dates and shows an overall score for legs, push and pull. Home works without the optional comparison tables. | No reference dataset in Git, exact percentile estimates or training recommendations. |

Prefer raw observations as the source of truth. Derived values should be recomputable, tested at boundaries, and labeled with defensible units and assumptions. Ship one slice at a time and update the docs/tests with each behavior change. Cloud accounts, general sync, and store distribution are outside this staged roadmap.
