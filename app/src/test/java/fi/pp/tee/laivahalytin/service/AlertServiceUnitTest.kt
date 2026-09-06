package fi.pp.tee.laivahalytin.service

import org.junit.Test
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * These tests re-implement their subjects rather than calling them: both live in private members
 * of [fi.pp.tee.laivahalytin.data.repository.PortRepository] (`getTimeRange` and the `distinctBy`
 * inside `fetchAllPortCalls`). They pin down the intended behaviour, but will not fail if the
 * repository drifts from it — change them together with it.
 */
class AlertServiceUnitTest {

    @Test
    fun testTimeRangeCalculation() {
        val now = Instant.now()
        val fromTime = now.minusSeconds(24 * 60 * 60)
        val toTime = now.plusSeconds(24 * 60 * 60)

        val formatter = DateTimeFormatter.ISO_INSTANT
        val fromTimeString = formatter.format(fromTime)
        val toTimeString = formatter.format(toTime)

        val hoursBetween = ChronoUnit.HOURS.between(fromTime, toTime)
        assert(hoursBetween == 48L) { "Time range should be 48 hours, but was $hoursBetween" }

        assert(fromTime.isBefore(now)) { "From time should be before now" }

        assert(toTime.isAfter(now)) { "To time should be after now" }

        assert(fromTimeString.isNotEmpty()) { "From time string should not be empty" }
        assert(toTimeString.isNotEmpty()) { "To time string should not be empty" }
        assert(fromTimeString.contains("T")) { "From time should be ISO format with T separator" }
        assert(toTimeString.contains("Z")) { "To time should be ISO format with Z suffix" }
    }
    
    @Test
    fun testDeduplicationLogic() {
        data class MockPortCall(val mmsi: String, val portCallId: String, val data: String)
        
        val etaCalls = listOf(
            MockPortCall("123456", "PC001", "eta_data"),
            MockPortCall("123456", "PC002", "eta_data"),
            MockPortCall("789012", "PC003", "eta_data")
        )
        
        val etdCalls = listOf(
            MockPortCall("123456", "PC001", "etd_data"), // Duplicate with ETA
            MockPortCall("345678", "PC004", "etd_data"),
            MockPortCall("789012", "PC005", "etd_data")
        )
        
        // A port call with both an ETA and an ETD comes back from both endpoints; the ETA copy
        // wins, so PC001 collapses 6 entries into 5.
        val allCalls = (etaCalls + etdCalls).distinctBy { "${it.mmsi}-${it.portCallId}" }

        assert(allCalls.size == 5) { "Should have 5 unique calls, but got ${allCalls.size}" }

        val pc001Calls = allCalls.filter { it.portCallId == "PC001" }
        assert(pc001Calls.size == 1) { "PC001 should appear only once after deduplication" }
    }
}
