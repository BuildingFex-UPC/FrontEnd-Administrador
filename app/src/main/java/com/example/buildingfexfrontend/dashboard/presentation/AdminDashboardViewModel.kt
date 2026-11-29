package com.example.buildingfexfrontend.dashboard.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.buildingfexfrontend.core.domain.model.AppException
import com.example.buildingfexfrontend.core.util.Dates
import com.example.buildingfexfrontend.finances.application.CollectionsUseCases
import com.example.buildingfexfrontend.finances.application.FinanceUseCases
import com.example.buildingfexfrontend.finances.domain.model.DashboardKpi
import com.example.buildingfexfrontend.incidents.application.IncidentsUseCases
import com.example.buildingfexfrontend.incidents.domain.model.Incident
import com.example.buildingfexfrontend.socialspaces.application.ReservationsUseCases
import com.example.buildingfexfrontend.socialspaces.domain.model.Reservation
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

data class ChartData(
    val labels: List<String> = emptyList(),
    val income: List<Double> = emptyList(),
    val expenses: List<Double> = emptyList(),
) {
    val hasData: Boolean
        get() = income.any { it > 0 } || expenses.any { it > 0 }
}

/**
 * US30: monthly evolution of delinquency. For each of the last months it holds
 * the amount billed (receipts due that month) and the part of it still unpaid
 * after its due date.
 */
data class DelinquencyData(
    val labels: List<String> = emptyList(),
    val billed: List<Double> = emptyList(),
    val overdue: List<Double> = emptyList(),
) {
    val hasData: Boolean
        get() = billed.any { it > 0 } || overdue.any { it > 0 }

    /** Delinquency rate (%) of the most recent month that has billing, or null. */
    val lastRate: Int?
        get() {
            val index = billed.indexOfLast { it > 0 }
            if (index < 0) return null
            return ((overdue[index] / billed[index]) * 100).toInt()
        }
}

/**
 * US30: groups the receipts by the month of their due date over the last
 * [months] months. A receipt is delinquent when it is not paid and its due
 * date is before [todayYmd]. Dates may come as `yyyy-MM-dd` or full ISO.
 */
fun buildDelinquency(
    receipts: List<com.example.buildingfexfrontend.finances.domain.model.Receipt>,
    now: YearMonth,
    todayYmd: String,
    months: Int = 6,
    label: (YearMonth) -> String = { it.toString() },
): DelinquencyData {
    val keys = (months - 1 downTo 0).map { now.minusMonths(it.toLong()) }
    val billed = keys.map { key ->
        receipts
            .filter { it.dueDate.take(7) == key.toString() }
            .sumOf { it.totalAmount() }
    }
    val overdue = keys.map { key ->
        receipts
            .filter {
                it.dueDate.take(7) == key.toString() &&
                    it.status != com.example.buildingfexfrontend.finances.domain.model.Receipt.STATUS_PAID &&
                    it.dueDate.take(10) < todayYmd
            }
            .sumOf { it.totalAmount() }
    }
    return DelinquencyData(labels = keys.map(label), billed = billed, overdue = overdue)
}

/** Bundle returned by the parallel dashboard loads (Kotlin has no built-in 5-tuple). */
private data class DashboardLoad(
    val kpi: DashboardKpi,
    val chart: ChartData,
    val recentIncidents: List<Incident>,
    val todayReservations: List<Reservation>,
    val upcomingReservations: List<Reservation>,
    val delinquency: DelinquencyData,
)

/**
 * US26: splits the admin's reservations into today's list (ordered by start
 * time) and the nearest upcoming ones (date then start time, max 5).
 * Dates may come as `yyyy-MM-dd` or full ISO — only the first 10 chars count.
 */
fun splitReservations(
    reservations: List<Reservation>,
    todayYmd: String,
): Pair<List<Reservation>, List<Reservation>> {
    val today = reservations
        .filter { it.date.take(10) == todayYmd }
        .sortedBy { it.startTime }
    val upcoming = reservations
        .filter { it.date.take(10) > todayYmd }
        .sortedWith(compareBy({ it.date }, { it.startTime }))
        .take(5)
    return today to upcoming
}

data class AdminDashboardUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val kpi: DashboardKpi = DashboardKpi(),
    val chart: ChartData = ChartData(),
    val recentIncidents: List<Incident> = emptyList(),
    /** US26: reservations of today (resumen de reservas del dashboard). */
    val todayReservations: List<Reservation> = emptyList(),
    /** US26: upcoming reservations, nearest first. */
    val upcomingReservations: List<Reservation> = emptyList(),
    /** US30: monthly evolution of delinquency. */
    val delinquency: DelinquencyData = DelinquencyData(),
)

/** Admin dashboard: KPIs, 6-month income/expense chart, recent incidents and reservations. */
class AdminDashboardViewModel(
    private val finances: FinanceUseCases,
    private val collections: CollectionsUseCases,
    private val incidents: IncidentsUseCases,
    private val reservations: ReservationsUseCases,
) : ViewModel() {

    private val _state = MutableStateFlow(AdminDashboardUiState())
    val state: StateFlow<AdminDashboardUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                val loaded = coroutineScope {
                    val kpiDeferred = async { finances.kpis() }
                    val incidentsDeferred = async {
                        incidents.listAll()
                            .sortedByDescending { it.createdAt.orEmpty() }
                            .take(5)
                    }
                    val reservationsDeferred = async { reservations.adminList() }
                    val delinquencyDeferred = async {
                        try {
                            buildDelinquency(
                                receipts = finances.receipts(),
                                now = YearMonth.now(),
                                todayYmd = Dates.todayYmd(),
                                label = { it.atDay(1).format(monthShortFormatter()).trimEnd('.') },
                            )
                        } catch (e: Exception) {
                            DelinquencyData()
                        }
                    }
                    val kpiValue = kpiDeferred.await()
                    val chartValue = buildChart(kpiValue)
                    val (todayList, upcomingList) =
                        splitReservations(reservationsDeferred.await(), Dates.todayYmd())
                    DashboardLoad(
                        kpi = kpiValue,
                        chart = chartValue,
                        recentIncidents = incidentsDeferred.await(),
                        todayReservations = todayList,
                        upcomingReservations = upcomingList,
                        delinquency = delinquencyDeferred.await(),
                    )
                }
                _state.update {
                    it.copy(
                        loading = false,
                        kpi = loaded.kpi,
                        chart = loaded.chart,
                        recentIncidents = loaded.recentIncidents,
                        todayReservations = loaded.todayReservations,
                        upcomingReservations = loaded.upcomingReservations,
                        delinquency = loaded.delinquency,
                    )
                }
            } catch (e: Throwable) {
                _state.update {
                    it.copy(loading = false, error = AppException.unexpected(e).userMessage())
                }
            }
        }
    }

    private suspend fun buildChart(kpi: DashboardKpi): ChartData {
        val fromApi = chartFromMonthly(kpi.monthlyChart)
        if (fromApi.hasData) return fromApi
        return try {
            val payments = finances.allPayments()
            val expenses = collections.expenses()
            val receipts = finances.receipts()
            chartFromTransactions(payments, expenses, receipts)
        } catch (e: Exception) {
            ChartData()
        }
    }
}

private val MonthShortEs: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM", Locale("es", "PE"))
private val MonthShortEn: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)

private fun monthShortFormatter(): DateTimeFormatter =
    if (com.example.buildingfexfrontend.core.i18n.AppLanguage.current ==
        com.example.buildingfexfrontend.core.i18n.Language.EN
    ) {
        MonthShortEn
    } else {
        MonthShortEs
    }

private fun labelFromMonthKey(monthKey: String): String {
    val parsed = runCatching { YearMonth.parse(monthKey) }.getOrNull() ?: return monthKey
    return parsed.atDay(1).format(monthShortFormatter()).trimEnd('.')
}

private fun chartFromMonthly(rows: List<com.example.buildingfexfrontend.finances.domain.model.MonthPoint>): ChartData =
    ChartData(
        labels = rows.map { labelFromMonthKey(it.monthKey) },
        income = rows.map { it.income },
        expenses = rows.map { it.expenses },
    )

private fun chartFromTransactions(
    payments: List<com.example.buildingfexfrontend.finances.domain.model.Payment>,
    expenses: List<com.example.buildingfexfrontend.finances.domain.model.AdminExpense>,
    receipts: List<com.example.buildingfexfrontend.finances.domain.model.Receipt>,
): ChartData {
    val now = YearMonth.now()
    val months = (5 downTo 0).map { now.minusMonths(it.toLong()) }
    val labels = months.map { it.atDay(1).format(monthShortFormatter()).trimEnd('.') }
    val income = months.map { key ->
        val fromPayments = payments
            .filter { it.paidAt.take(7) == key.toString() }
            .sumOf { it.amount }
        if (fromPayments > 0) {
            fromPayments
        } else {
            receipts
                .filter { it.status == "Paid" && it.issueDate.take(7) == key.toString() }
                .sumOf { it.amount + it.lateFee + it.extraCharges }
        }
    }
    val expenseData = months.map { key ->
        expenses
            .filter { it.purchaseDate.take(7) == key.toString() }
            .sumOf { it.amount }
    }
    return ChartData(labels = labels, income = income, expenses = expenseData)
}
