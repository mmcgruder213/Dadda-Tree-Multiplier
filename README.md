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
- The final two rows are added with a ripple-carry adder built from the same
  full-adder module.
- The generator entry point emits a 32-bit instance to `generated/`
  (Verilog and FIRRTL).

## Repository layout

- `src/main/scala/dadda_tree_mult.scala` — Chisel source: `FullAdder`,
  `HalfAdder`, `RippleCarryAdder`, and `DaddaTreeMultiplier`.
- `src/test/scala/test.scala` — ChiselTest directed tests.
- `generated/` — generated Verilog/FIRRTL and the cocotb testbench.
- `dadda_multiplier_project/` — Caravel user-project scaffold with an
  OpenLane configuration for `DaddaTreeMultiplier`.

## Verification

- ChiselTest (4-bit instance): directed cases including 3×3, 0×5, 7×8, and
  15×15 (maximum operands).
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
