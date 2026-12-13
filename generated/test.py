# Cocotb testbench for the generated 32-bit DaddaTreeMultiplier Verilog.
import cocotb
import os
import random
from cocotb.triggers import Timer
from cocotb.runner import get_runner
from pathlib import Path

MASK32 = 0xFFFFFFFF


async def check(dut, a, b):
    dut.io_a.value = a
    dut.io_b.value = b
    await Timer(1, "ns")
    assert dut.io_product.value == a * b, f"{a:#x} * {b:#x}"


@cocotb.test()
async def multiplier_basic_test(dut):
    await check(dut, 14, 14)


@cocotb.test()
async def multiplier_all_test(dut):
    # Exhaustive over all operand pairs 0-255 (65,536 combinations).
    for i in range(256):
        for j in range(256):
            await check(dut, i, j)


@cocotb.test()
async def multiplier_corner_test(dut):
    # Corner patterns: zero/one, all-ones, MSB-only, alternating bits,
    # and every power of two against max and against itself.
    corners = [0, 1, 2, MASK32, MASK32 - 1, 0x80000000, 0x7FFFFFFF,
               0x80000001, 0xAAAAAAAA, 0x55555555, 0xFFFF0000, 0x0000FFFF]
    for a in corners:
        for b in corners:
            await check(dut, a, b)
    for k in range(32):
        p = 1 << k
        await check(dut, p, MASK32)
        await check(dut, p, p)
        await check(dut, p - 1, MASK32)


@cocotb.test()
async def multiplier_random_32bit_test(dut):
    rng = random.Random(1234)
    for _ in range(2000):
        await check(dut, rng.getrandbits(32), rng.getrandbits(32))
    # Random operands with restricted bit widths, so high columns are
    # sparse in some runs and dense in others.
    for bits in (8, 12, 16, 24, 31):
        for _ in range(200):
            await check(dut, rng.getrandbits(bits), rng.getrandbits(bits))


def test_multiplier_runner():
    sim = os.getenv("SIM", "icarus")
    proj_path = Path(__file__).resolve().parent
    sources = [proj_path / "DaddaTreeMultiplier.v"]
    runner = get_runner(sim)
    runner.build(
        verilog_sources=sources,
        hdl_toplevel="DaddaTreeMultiplier",
        always=True,
        waves=True,
        timescale=("1ns", "1ps"),
        build_args=[],
    )
    runner.test(
        hdl_toplevel="DaddaTreeMultiplier", test_module="test", test_args=[]
    )


if __name__ == "__main__":
    test_multiplier_runner()
