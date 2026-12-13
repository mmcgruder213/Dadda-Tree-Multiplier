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
- `src/test/scala/test.scala` — ChiselTest exhaustive, randomized, and
  corner-pattern tests across multiple widths.
- `generated/` — generated Verilog/FIRRTL and the cocotb testbench.
- `dadda_multiplier_project/` — Caravel user-project scaffold with an
  OpenLane configuration for `DaddaTreeMultiplier`. Its RTL copy matches the
  current prefix-adder design; the committed GDS/signoff artifacts predate
  the prefix-adder and parallel-reduction changes and would need an OpenLane rerun to refresh.

## Verification

- ChiselTest (`DaddaTreeMultiplier`): exhaustive over all operand pairs at
  2, 4, and 6 bits; 200 randomized pairs at each of 8, 12, 16, 24, and 32
  bits (non-power-of-two widths exercise different Dadda height sequences);
  and corner-pattern crosses at those widths (0, 1, all-ones, MSB-only,
  alternating 0xAAAA…/0x5555…, every power of two against max and itself),
  all checked against `a * b`.
- ChiselTest (`KoggeStoneAdder`): exhaustive over all operand and carry-in
  combinations at 4 and 6 bits; 200 randomized cases at each of 5, 8, 12,
  16, 31, 32, 63, and 64 bits (64 is the width the 32-bit multiplier's
  final adder uses); plus carry-propagation stress patterns (all-ones + 1,
  alternating bits) at every width.
- ChiselTest (`HalfAdder`): exhaustive over both input bits.
- cocotb against the generated Verilog: a directed 14×14 check, an
  exhaustive sweep of all operand pairs from 0–255 (65,536 combinations),
  corner-pattern crosses including every power of two, 2,000 randomized
  32-bit operand pairs, and 200 randomized pairs at each restricted width
  (8, 12, 16, 24, 31 bits), asserting `product == a * b` for each.

## Synthesis results

The 32-bit design was synthesized with Yosys 0.44 (`synth -flatten`,
`dfflibmap`, ABC `-fast`) to the sky130 `sky130_fd_sc_hd` standard-cell
library (typical corner, tt_025C_1v80) and analyzed with OpenSTA, in a
registered wrapper (operands registered in, product registered out) under a
10 ns clock with 1 ns I/O delays. For comparison, a naive behavioral
multiplier (`a * b` in Verilog, architecture chosen by Yosys/ABC) went
through the identical flow:

| Metric | Dadda + Kogge-Stone | Naive (`a * b`) |
|---|---|---|
| Critical path delay | **6.15 ns** | 7.00 ns |
| Worst slack @ 10 ns | **+3.73 ns** | +2.88 ns |
| Logic depth (levels) | **39** | 46 |
| Cells | 10,292 | 9,102 |
| Area | 56,529 µm² | 50,013 µm² |
| Total power | 2.40 mW | 2.18 mW |

The Dadda tree is ~12% faster on the critical path, at the classic cost of
more area and power from its parallel compressors and denser wiring.
(An earlier version of the reduction applied compressors serially instead
of in parallel stages, giving an 80.13 ns path at 522 logic levels;
restructuring it into true Dadda stages is what produced the numbers
above.)

Caveats: these are synthesis-level results only — no place-and-route,
parasitics, or signoff, so post-route delays will be worse for both
designs. Power assumes uniform 0.1 switching activity rather than
simulation data, and only the typical corner was analyzed. The committed
GDS/signoff artifacts predate the Kogge-Stone and parallel-reduction
changes and would need an OpenLane rerun to refresh.

## Building

Requires a JDK and sbt. Chisel 3.6.0 / Scala 2.13.10 (see `build.sbt`).

    sbt test   # ChiselTest suite
    sbt run    # regenerate Verilog into generated/

The cocotb testbench in `generated/test.py` uses Icarus Verilog by default
(`SIM` environment variable overrides the simulator).

## Tools

Chisel · Scala · Verilog · ChiselTest · cocotb · Icarus Verilog · OpenLane · Caravel
