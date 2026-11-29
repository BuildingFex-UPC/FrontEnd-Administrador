package com.example.buildingfexfrontend

import com.example.buildingfexfrontend.dashboard.presentation.buildDelinquency
import com.example.buildingfexfrontend.finances.domain.model.Receipt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.YearMonth

/** US30: monthly evolution of delinquency shown on the admin dashboard. */
class DelinquencyEvolutionTest {

    private val now = YearMonth.of(2026, 11)
    private val today = "2026-11-20"

    private fun receipt(dueDate: String, amount: Double, status: String) =
        Receipt(residentId = "r1", dueDate = dueDate, amount = amount, status = status)

    @Test
    fun coversTheLastSixMonths() {
        val data = buildDelinquency(emptyList(), now, today)

        assertEquals(listOf("2026-06", "2026-07", "2026-08", "2026-09", "2026-10", "2026-11"), data.labels)
        assertFalse(data.hasData)
    }

    @Test
    fun unpaidReceiptsPastTheirDueDateAreDelinquent() {
        val data = buildDelinquency(
            listOf(
                receipt("2026-10-05", 300.0, Receipt.STATUS_PENDING),
                receipt("2026-10-05", 300.0, Receipt.STATUS_PAID),
            ),
            now,
            today,
        )

        assertEquals(600.0, data.billed[4], 0.001)
        assertEquals(300.0, data.overdue[4], 0.001)
    }

    @Test
    fun receiptsNotYetDueAreNotDelinquent() {
        val data = buildDelinquency(
            listOf(receipt("2026-11-30", 300.0, Receipt.STATUS_PENDING)),
            now,
            today,
        )

        assertEquals(300.0, data.billed[5], 0.001)
        assertEquals(0.0, data.overdue[5], 0.001)
    }

    @Test
    fun rateUsesTheLastMonthWithBilling() {
        val data = buildDelinquency(
            listOf(
                receipt("2026-10-05", 300.0, Receipt.STATUS_PENDING),
                receipt("2026-10-05", 100.0, Receipt.STATUS_PAID),
            ),
            now,
            today,
        )

        assertEquals(75, data.lastRate)
        assertNull(buildDelinquency(emptyList(), now, today).lastRate)
    }
}
