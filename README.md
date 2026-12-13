# Dadda Tree Multiplier

A parameterized Dadda tree multiplier written in Chisel (Scala), generated to
Verilog, and verified at both the Chisel and RTL levels. The repository also
contains an OpenLane / Caravel user-project setup for the design.

## Design

- `DaddaTreeMultiplier(width)` takes two `width`-bit unsigned inputs and
  produces a `2 * width`-bit product.
- Partial products are generated for every bit pair, then reduced in Dadda
  stages: each column is compressed toward the Dadda target heights
  (2, 3, 4, 6, 9, …) using half adders and full adders, so carries move to the
  next column as the tree narrows.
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
  the prefix-adder change and would need an OpenLane rerun to refresh.

## Verification

- ChiselTest (4-bit instance): directed cases including 3×3, 0×5, 7×8, and
  15×15 (maximum operands).
- ChiselTest (`KoggeStoneAdder`): exhaustive over all 4-bit operand and
  carry-in combinations, plus 200 randomized 63-bit cases — the width the
  32-bit multiplier's final adder actually uses.
- cocotb against the generated Verilog: a directed 14×14 check plus an
  exhaustive sweep of all operand pairs from 0–255 (65,536 combinations),
  asserting `product == a * b` for each.

## Building

Requires a JDK and sbt. Chisel 3.6.0 / Scala 2.13.10 (see `build.sbt`).

    sbt test   # ChiselTest suite
    sbt run    # regenerate Verilog into generated/

The cocotb testbench in `generated/test.py` uses Icarus Verilog by default
(`SIM` environment variable overrides the simulator).

## Tools

Chisel · Scala · Verilog · ChiselTest · cocotb · Icarus Verilog · OpenLane · Caravel
