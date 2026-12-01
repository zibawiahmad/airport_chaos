# CP3 – Airport Chaos: Flight Scheduling & Crisis Recovery Engine (Java)

CSC310 Algorithms and Data Structures. This is a console program. It loads `airport_flights.csv`, keeps every runway conflict-free, runs the three crisis scenarios and benchmarks the required algorithms.

The program uses only the Java standard library: file I/O, `ArrayList`, `Random` and timing. The registry, BSTs, sorts, matrix multiplication and perfect hashing are all written by hand. It does not call `Map`, `Set`, `TreeMap`, `Collections.sort` or `Arrays.sort` anywhere.

## Build and run (Java 11 or newer)

```bash
./run.sh                 # interactive numbered menu
./run.sh test            # 18 automated tests
./run.sh scenarios       # the three official scenarios, each from a fresh LOAD
./run.sh bench [ALL|HASH|BST|SORT|MATRIX]
./run.sh batch scenarios/demo_all_modules.txt
```
On Windows, use `run.bat` with the same arguments. To build by hand:
```bash
javac -d out src/airport/*.java
java -cp out airport.Main --batch scenarios/scenario_A_runway_closure.txt
```
Run every command from the project root so that `data/airport_flights.csv` resolves. The official CSV in `data/` is unchanged.

## Command syntax (batch file or interactive)
Timestamps are written `"YYYY-MM-DD HH:MM"`. The quotes are optional. Lines starting with `#` are comments.

| Command | Meaning |
|---|---|
| `LOAD <csv>` | Reset all state and load the file. Bad rows are rejected with a reason. |
| `STATS` | Status counts, BST heights/roots, hash load factor, probes, collisions, and a consistency check |
| `LIST_RUNWAY <R> ["from" "to"]` | Inorder listing, or a time-range search on start times |
| `FIND <id>` | Hash lookup, showing the probe count |
| `ADD <id> <airline> <orig> <dest> <R> "start" "end" <prio>` | Rejected on duplicate ID or conflict |
| `CANCEL <id>` | Sets the status to CANCELLED and removes the flight from its BST. The registry keeps it. |
| `RESCHEDULE <id> "start" ["end"]` | Keeps the duration if no end is given. Refuses on conflict. |
| `CHECK_CONFLICT <R> "start" "end"` | Predecessor/successor test. Lists every conflicting ID. |
| `PREDSUCC <R> "time"` | Shows the BST predecessor and successor |
| `RUNWAY_CLOSURE <R> "start" "end"` | Scenario A |
| `EMERGENCY_INSERT <id> <airline> <orig> <dest> <R> "start" "end" <prio> [ACCEPT]` | Scenario B. Without `ACCEPT` it only reports. In the interactive menu it asks y/n. |
| `MASS_CANCEL "start" "end"` | Scenario C |
| `SORT_PRIORITY [n]`, `SORT_ID [NUMERIC] [n]`, `STABILITY_DEMO` | Counting sort and radix sorts |
| `ANALYZE` | Maximum-subarray disruption window (divide and conquer, checked against O(n²)) |
| `MATRIX [cutoff]` | OD flight-count matrix and A×A, classical vs Strassen |
| `PERFECT_HASH [k ...]` | FKS table for the 20 rule IDs, with present/absent lookups |
| `BENCHMARK [which]`, `TRACE ON/OFF`, `CHECK_CONSISTENCY`, `DELETE <id>`, `RUN <file>`, `HELP`, `EXIT` | |

`TRACE ON` prints hash probe sequences, BST search paths, predecessor/successor neighbours, delete cases, sort passes and FKS attempts.

## Module → algorithm → file

| Module | Algorithm | File |
|---|---|---|
| A Registry | Universal hashing `((a·k+b) mod p) mod m`, linear probing, tombstones, rehash | `FlightHashTable.java` |
| B Scheduler | Unbalanced BST per runway, key (start, id); insert/search/delete/pred/succ/range | `RunwayBST.java` |
| C Crisis | Greedy recovery (priority, original start, id), 5-minute steps, 120-minute cap | `AirportSystem.java` |
| D Sorting | Stable counting sort; LSD radix by characters and by numeric key; merge-sort baseline | `Sorting.java` |
| E D&C | Maximum subarray, plus an O(n²) reference | `MaxSubarray.java`, `Analysis.java` |
| F Matrices | Classical O(n³), Strassen with padding, cropping and a cutoff | `MatrixOps.java`, `Analysis.java` |
| G Perfect hash | Two-level FKS with s² second-level tables | `PerfectHash.java` |
| CLI / tests / bench | Menu, batch runner, 18 tests, benchmarks | `CommandRunner.java`, `Tests.java`, `Benchmark.java` |

## Documented parameters
- **ID → integer:** `k = Σ c_i·131^(L-1-i) mod 1,000,000,007` (Horner's rule). Lookups always compare the full string, so two IDs that encode to the same k are never confused.
- **Universal hash:** `p = 1,000,000,007` (prime, and larger than every k). `a ∈ [1,p-1]` and `b ∈ [0,p-1]` come from `Random(seed 2026)`, so runs are deterministic. m starts at 16 and doubles. The table rehashes, with new a and b, when (live + tombstones)/m would exceed 0.5. `a·k < 10^18` fits in a `long`.
- **Radix numeric key:** base 37 over the first 12 characters, with pad = 0, digits = 1..10 and letters = 11..36. 37¹² < 2⁶³. The sort uses 8-bit digits. Equal keys are re-sorted by the exact character radix sort, which makes the result collision-safe.
- **Strassen cutoff:** default 32 in the benchmarks (the `MATRIX` command uses 2 so the recursion actually runs on the 14×14 matrix, padded to 16). Cutoff 1 is pure Strassen.
- **FKS:** `p = 1,000,000,007`, level-1 m = n = 20. The level-1 parameters are redrawn until Σs² ≤ 4n. Each bucket's (a_j, b_j) is redrawn until it has no collision.
- **Max-subarray tie rule:** larger sum, then the shorter range, then the earlier start. An all-zero array returns `[0..0]` with sum 0, reported as "no disruption".

## Official scenario results (each from a fresh LOAD)
- **A – RUNWAY_CLOSURE R1 09:00–11:00:** 18 flights affected (F910078 08:59–09:04 overlaps the start). 1 delayed (BA10079 → 11:00, +114 min), 17 cancelled, 114 total delay minutes. R1 is very busy, with a 5-minute flight every 7 minutes. The only free 5-minute-aligned slot within the 120-minute cap is 11:00, which became free because B610095 was taken off the runway.
- **B – EMERGENCY_INSERT EM90001 R1 09:00–09:05:** conflicts with **F910078**. The earliest conflict-free later slot on the 5-minute grid is **23:20–23:25**. It is inserted only with `ACCEPT` or a "y" answer.
- **C – MASS_CANCEL 14:00–15:00:** 45 flights cancelled (9 per runway). They are removed from the BSTs and kept in the registry as CANCELLED.

The full outputs are in `results/scenarios_output.txt`, and the benchmarks are in `results/benchmark_output.txt` and `results/benchmarks.csv`.

## Complexity summary
| Operation | Cost |
|---|---|
| Hash insert/find/delete | O(1) expected for α ≤ 0.5; O(n) worst case. Rehash is O(n), amortized O(1). |
| BST insert/search/delete/pred/succ | O(h): about O(log n) for random order, O(n) for sorted input |
| Conflict check | O(h + c·h), where c = number of conflicts reported |
| Range search | O(h + r) for r results |
| Runway closure | O((a + h)·h + a·(120/5)·h) for a affected flights |
| Counting sort | O(n + k); radix O(d(n + σ)) |
| Max subarray D&C | T(n) = 2T(n/2) + O(n) = O(n log n); reference O(n²) |
| Classical / Strassen | O(n³) / O(n^2.807) |
| FKS lookup | O(1) worst case; O(n) expected space |

## Before submitting
Push to GitHub and tag the interview version with `git tag interview-2026-11-28`. Disclose AI assistance in the report as the handout requires (tool, purpose, affected code).
