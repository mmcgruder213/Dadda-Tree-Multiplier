# Dadda Tree Multiplier

A parameterized Dadda tree multiplier written in Chisel (Scala), generated to
Verilog, and verified at both the Chisel and RTL levels. The repository also
contains an OpenLane / Caravel user-project setup for the design.

## Design

- `DaddaTreeMultiplier(width)` takes two `width`-bit unsigned inputs and
  produces a `2 * width`-bit product.
- Partial products are generated for every bit pair, then reduced in true
  parallel Dadda stages: in each stage, every column is compressed
  simultaneously toward the next Dadda target height (…, 28, 19, 13, 9, 6,
  4, 3, 2 for 32-bit operands) using as many half/full adders in parallel
  as the column needs, with carries landing in the next column for the
  following stage. Each stage therefore adds only one full-adder delay,
  and the whole reduction is 8 stages deep at 32 bits.
- The final two rows are added with a **Kogge-Stone parallel-prefix adder**
  (`KoggeStoneAdder`). Per-bit generate/propagate pairs are combined in
  log2(width) prefix stages, each doubling the span over which carries are
  resolved, so carry delay grows logarithmically instead of rippling through
  every bit. That keeps the final addition in step with the Dadda tree's own
  logarithmic depth, at the cost of roughly width · log2(width) prefix cells
  and denser wiring.
- The generator entry point emits a 32-bit instance to `generated/`
  (Verilog and FIRRTL).

## Repository layout

- `src/main/scala/dadda_tree_mult.scala` — Chisel source: `HalfAdder`,
  `KoggeStoneAdder`, and `DaddaTreeMultiplier`.
- `src/test/scala/test.scala` — ChiselTest directed tests.
- `generated/` — generated Verilog/FIRRTL and the cocotb testbench.
- `dadda_multiplier_project/` — Caravel user-project scaffold with an
  OpenLane configuration for `DaddaTreeMultiplier`. Its RTL copy matches the
  current prefix-adder design; the committed GDS/signoff artifacts predate
  the prefix-adder and parallel-reduction changes and would need an OpenLane rerun to refresh.

## Verification

- ChiselTest (4-bit instance): directed cases including 3×3, 0×5, 7×8, and
  15×15 (maximum operands).
- ChiselTest (32-bit instance): 200 randomized operand pairs plus corner
  cases (0, 2^32−1 squared, 0x80000000 squared, 0xAAAAAAAA × 0x55555555),
  checked against `a * b`.
- ChiselTest (`KoggeStoneAdder`): exhaustive over all 4-bit operand and
  carry-in combinations, plus 200 randomized 63-bit cases — the width the
  32-bit multiplier's final adder actually uses.
- cocotb against the generated Verilog: a directed 14×14 check, an
  exhaustive sweep of all operand pairs from 0–255 (65,536 combinations),
  and 500 randomized 32-bit operand pairs plus corner cases, asserting
  `product == a * b` for each.

## Building

Requires a JDK and sbt. Chisel 3.6.0 / Scala 2.13.10 (see `build.sbt`).

    sbt test   # ChiselTest suite
    sbt run    # regenerate Verilog into generated/

The cocotb testbench in `generated/test.py` uses Icarus Verilog by default
(`SIM` environment variable overrides the simulator).

## Tools

Chisel · Scala · Verilog · ChiselTest · cocotb · Icarus Verilog · OpenLane · Caravel
