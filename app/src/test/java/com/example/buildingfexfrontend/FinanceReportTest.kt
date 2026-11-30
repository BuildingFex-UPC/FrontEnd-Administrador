package com.example.buildingfexfrontend

import com.example.buildingfexfrontend.finances.domain.FinanceReport
import com.example.buildingfexfrontend.finances.domain.ResidentFinancialStatus
import com.example.buildingfexfrontend.finances.domain.model.FinanceSettings
import com.example.buildingfexfrontend.residents.domain.model.Resident
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** US08: data exported in the financial report PDF. */
class FinanceReportTest {

    private val settings = FinanceSettings(baseMonthlyExpense = 150.0, lateFeeRate = 0.05)

    private fun status(name: String, code: String, overall: String, pending: Double) = ResidentFinancialStatus(
        resident = Resident(id = name, name = name, floor = "3", code = code),
        nextPaymentDate = "2026-12-05",
        daysUntilNextPayment = 6,
        overallStatus = overall,
        receipts = emptyList(),
        pendingAmount = pending,
    )

    @Test
    fun summarizesTotalsAndCounts() {
        val report = FinanceReport.from(
            listOf(
                status("Ana", "301-AB12", "Paid", 0.0),
                status("Luis", "302-CD34", "Overdue", 157.5),
                status("Rosa", "303-EF56", "Pending", 150.0),
            ),
            settings,
            today = "2026-11-29",
        )

        assertTrue(report.hasData)
        assertEquals(3, report.rows.size)
        assertEquals(1, report.paidCount)
        assertEquals(1, report.overdueCount)
        assertEquals(307.5, report.totalPending, 0.001)
        assertEquals("2026-11-29", report.generatedOn)
        assertEquals(150.0, report.baseMonthlyExpense, 0.001)
    }

    @Test
    fun rowShowsDepartmentWithoutInviteSuffix() {
        val row = FinanceReport.from(listOf(status("Luis", "302-CD34", "Overdue", 157.5)), settings, "2026-11-29").rows.single()

        assertEquals("302", row.department)
        assertEquals("3", row.floor)
        assertEquals("2026-12-05", row.nextPaymentDate)
    }

    @Test
    fun residentWithoutReceiptsHasNoNextPayment() {
        val row = FinanceReport.from(listOf(status("Rosa", "303", "None", 0.0)), settings, "2026-11-29").rows.single()

        assertNull(row.nextPaymentDate)
    }

    @Test
    fun emptyBuildingHasNothingToExport() {
        val report = FinanceReport.from(emptyList(), settings, "2026-11-29")

        assertFalse(report.hasData)
        assertEquals(0.0, report.totalPending, 0.001)
    }
}
