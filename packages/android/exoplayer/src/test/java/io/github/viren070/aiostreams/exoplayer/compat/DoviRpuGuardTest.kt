// Adapted from Nuvio Arc e216dcd. See ARC.md.
package io.github.viren070.aiostreams.exoplayer.compat

import io.github.viren070.aiostreams.exoplayer.compat.DoviRpuGuard.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DoviRpuGuardTest {
    private data class Case(val name: String, val verdict: Verdict, val profile: Int, val escaped: Boolean, val bytes: ByteArray)

    // The same cases the native guard is checked against on the PC.
    private val cases: List<Case> by lazy {
        javaClass.classLoader!!.getResourceAsStream("dovi/rpu-guard-cases.txt")!!.bufferedReader().readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { line ->
                val (name, verdict, profile, escaped, hex) = line.trim().split(Regex("\\s+"))
                Case(name, Verdict.entries[verdict.toInt()], profile.toInt(), escaped == "1", hex.hexToBytes())
            }
    }

    private fun String.hexToBytes() = ByteArray(length / 2) { substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    @Test
    fun staticMetadataForHdrFallback() {
        for (profile in listOf("p7", "p8")) {
            val result = DoviRpuGuard.check(case(profile).bytes)
            val meta = requireNotNull(result.metadata)
            assertTrue(meta.sourceMinPq < meta.sourceMaxPq)
            assertTrue(Hdr10SeiInjector.buildSeiNals(meta).isNotEmpty())
        }
        assertEquals(null, DoviRpuGuard.check(case("short").bytes).metadata)
    }

    private fun case(name: String) = cases.single { it.name == name }

    @Test
    fun test_every_shared_case_gets_the_expected_verdict_and_profile() {
        assertTrue(cases.size >= 27)
        for (c in cases) {
            assertEquals(c.name, DoviRpuGuard.Result(c.verdict, c.profile), DoviRpuGuard.check(c.bytes, escaped = c.escaped).copy(metadata = null))
        }
    }

    @Test
    fun test_valid_RPUs_of_profiles_5_7_and_8_pass_and_report_their_profile() {
        assertEquals(DoviRpuGuard.Result(Verdict.OK, 5), DoviRpuGuard.check(case("p5").bytes).copy(metadata = null))
        assertEquals(DoviRpuGuard.Result(Verdict.OK, 7), DoviRpuGuard.check(case("p7").bytes).copy(metadata = null))
        assertEquals(DoviRpuGuard.Result(Verdict.OK, 8), DoviRpuGuard.check(case("p8").bytes).copy(metadata = null))
    }

    @Test
    fun test_the_shapes_that_abort_libdovi_are_refused() {
        assertEquals(Verdict.TOO_SHORT, DoviRpuGuard.check(case("mostly-zero").bytes, escaped = false).verdict)
        assertEquals(Verdict.BAD_CURVE, DoviRpuGuard.check(case("curve-type-2").bytes).verdict)
        assertEquals(Verdict.BAD_CURVE, DoviRpuGuard.check(case("linear-polynomial").bytes).verdict)
        assertEquals(Verdict.BAD_PIECES, DoviRpuGuard.check(case("pivots-1000").bytes).verdict)
        assertEquals(Verdict.BAD_BLOCKS, DoviRpuGuard.check(case("block-count-huge").bytes).verdict)
        assertEquals(Verdict.BAD_BLOCK_SIZE, DoviRpuGuard.check(case("l8-length-11").bytes).verdict)
    }

    @Test
    fun test_any_changed_byte_fails_the_checksum() {
        val good = case("p8").bytes
        for (i in 8 until good.size - 6 step 7) {
            val bad = good.copyOf()
            bad[i] = (bad[i].toInt() xor 0x40).toByte()
            val verdict = DoviRpuGuard.check(bad).verdict
            assertTrue("byte $i: $verdict", verdict != Verdict.OK)
        }
    }

    @Test
    fun test_an_RPU_inside_a_larger_buffer_is_read_at_its_offset() {
        val rpu = case("p8").bytes
        val sample = ByteArray(10) { 0x55 } + rpu + ByteArray(6) { 0x66 }
        assertEquals(DoviRpuGuard.Result(Verdict.OK, 8), DoviRpuGuard.check(sample, 10, rpu.size).copy(metadata = null))
        assertEquals(Verdict.TOO_SHORT, DoviRpuGuard.check(sample, sample.size - 5, 20).verdict)
        assertEquals(Verdict.TOO_SHORT, DoviRpuGuard.check(sample, -1, 30).verdict)
    }

    @Test
    fun test_trailing_zero_bytes_after_the_end_byte_are_allowed() {
        val padded = case("p8").bytes + ByteArray(8)
        assertEquals(DoviRpuGuard.Result(Verdict.OK, 8), DoviRpuGuard.check(padded).copy(metadata = null))
    }

    @Test
    fun test_oversized_input_is_refused_without_reading_it() {
        val big = case("p8").bytes.copyOf(DoviRpuGuard.MAX_RPU_BYTES + 1)
        assertEquals(Verdict.TOO_LARGE, DoviRpuGuard.check(big).verdict)
    }

    @Test
    fun test_checksum_matches_the_MPEG_2_CRC_check_value() {
        val data = "123456789".toByteArray()
        assertEquals(0x0376E6E7, DoviRpuGuard.crc32Mpeg2(data, 0, data.size))
    }
}
