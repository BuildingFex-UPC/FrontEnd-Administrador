package com.example.buildingfexfrontend.finances.domain

import com.example.buildingfexfrontend.finances.domain.model.FinanceSettings
import com.example.buildingfexfrontend.residents.domain.DepartmentNumber

/** US08: one resident line of the exported financial report. */
data class FinanceReportRow(
    val name: String,
    val floor: String,
    val department: String,
    /** Raw status: 'Paid' | 'Pending' | 'Overdue' | 'None'. */
    val status: String,
    val pendingAmount: Double,
    val nextPaymentDate: String?,
)

/** US08: snapshot of the building finances exported to PDF for the board. */
data class FinanceReport(
    val generatedOn: String,
    val baseMonthlyExpense: Double,
    val lateFeeRate: Double,
    val rows: List<FinanceReportRow>,
) {
    val totalPending: Double get() = rows.sumOf { it.pendingAmount }
    val paidCount: Int get() = rows.count { it.status == "Paid" }
    val overdueCount: Int get() = rows.count { it.status == "Overdue" }
    val hasData: Boolean get() = rows.isNotEmpty()

    companion object {
        fun from(
            statuses: List<ResidentFinancialStatus>,
            settings: FinanceSettings,
            today: String,
        ) = FinanceReport(
            generatedOn = today,
            baseMonthlyExpense = settings.baseMonthlyExpense,
            lateFeeRate = settings.lateFeeRate,
            rows = statuses.map {
                FinanceReportRow(
                    name = it.resident.name,
                    floor = it.resident.floor,
                    department = DepartmentNumber.departmentOf(it.resident.code),
                    status = it.overallStatus,
                    pendingAmount = it.pendingAmount,
                    nextPaymentDate = if (it.hasNoReceipts) null else it.nextPaymentDate,
                )
            },
        )
    }
}
