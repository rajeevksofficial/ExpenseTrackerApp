package com.expensetracker.app

import android.app.DatePickerDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Toast
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import android.text.Editable
import android.text.TextWatcher
import com.expensetracker.app.databinding.ActivityMainBinding
import com.expensetracker.app.databinding.DialogAddExpenseBinding
import com.expensetracker.app.databinding.DialogSettingsBinding
import com.expensetracker.app.databinding.ItemCategorySummaryBinding
import com.expensetracker.app.databinding.ItemMonthSummaryBinding
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var dbHelper: ExpenseDatabaseHelper
    private lateinit var expenseAdapter: ExpenseAdapter

    private val backgroundExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val loadGeneration = AtomicInteger(0)
    private var suppressSearchListener = false

    private val importCsvLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { handleCsvImportUri(it) }
    }

    private var currentPeriod = ViewPeriod.MONTHLY
    private val calendar = Calendar.getInstance()
    private var currentPeriodExpenses: List<Expense> = emptyList()

    private val selectedTabBg by lazy { ContextCompat.getDrawable(this, R.drawable.bg_tab_selected) }
    private val selectedTabTextColor by lazy { ContextCompat.getColor(this, R.color.white) }
    private val unselectedTabTextColor by lazy { ContextCompat.getColor(this, R.color.text_secondary) }
    private val totalSpentRedColor by lazy { ContextCompat.getColor(this, R.color.total_spent_red) }
    private val primaryColor by lazy { ContextCompat.getColor(this, R.color.primary) }
    private val textPrimaryColor by lazy { ContextCompat.getColor(this, R.color.text_primary) }
    private val textMutedColor by lazy { ContextCompat.getColor(this, R.color.text_muted) }

    private val categories = arrayOf(
        "Food & Dining",
        "Transportation",
        "Groceries",
        "Bills & Utilities",
        "Entertainment",
        "Health",
        "Shopping",
        "Other"
    )

    private val paymentMethods = arrayOf("Card", "UPI", "Cash", "Net Banking")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!SecurityManager.isMasterPinSet(this)) {
            val intent = Intent(this, AuthActivity::class.java)
            startActivity(intent)
            finish()
            return
        }

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        dbHelper = ExpenseDatabaseHelper(this)
        backgroundExecutor.execute {
            dbHelper.seedSampleDataIfEmpty()
        }

        setupRecyclerView()
        setupListeners()
        updateTabSelectionUI()
        loadExpenses()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        backgroundExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun setupRecyclerView() {
        expenseAdapter = ExpenseAdapter(
            currencySymbol = CurrencyManager.getCurrencySymbol(this),
            onEditClick = { expense ->
                showAddOrEditExpenseDialog(expense)
            },
            onDeleteClick = { expense ->
                confirmDeleteExpense(expense)
            }
        )
        binding.rvExpenses.apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = expenseAdapter
            itemAnimator = null
            setHasFixedSize(true)
        }
    }

    private fun setupListeners() {
        // Tab clicks
        binding.tabDaily.setOnClickListener {
            switchPeriod(ViewPeriod.DAILY)
        }

        binding.tabMonthly.setOnClickListener {
            switchPeriod(ViewPeriod.MONTHLY)
        }

        binding.tabYearly.setOnClickListener {
            switchPeriod(ViewPeriod.YEARLY)
        }

        // Period navigation buttons
        binding.btnPrevPeriod.setOnClickListener {
            navigatePeriod(-1)
        }

        binding.btnNextPeriod.setOnClickListener {
            navigatePeriod(1)
        }

        // Export Menu Button (PDF & Excel)
        binding.btnExport.setOnClickListener { view ->
            showExportMenu(view)
        }

        // Import CSV Menu Button (Sample CSV Download & Import CSV)
        binding.btnImportCsv.setOnClickListener { view ->
            showImportMenu(view)
        }

        // Quick Import CSV Button in Empty State
        binding.btnEmptyImportCsv.setOnClickListener { view ->
            showImportMenu(view)
        }

        // Settings Button
        binding.btnSettings.setOnClickListener {
            showSettingsDialog()
        }

        // Monthly Group View Toggle
        binding.btnToggleGroupView.setOnClickListener {
            val current = CurrencyManager.isGroupByDateEnabled(this)
            CurrencyManager.setGroupByDateEnabled(this, !current)
            loadExpenses()
        }

        // Floating Action Button
        binding.fabAddExpense.setOnClickListener {
            showAddOrEditExpenseDialog(null)
        }

        // Search text watcher
        binding.etSearchTransactions.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (!suppressSearchListener) {
                    filterAndDisplayTransactions()
                }
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        // Clear Search Button
        binding.btnClearSearch.setOnClickListener {
            binding.etSearchTransactions.text?.clear()
        }

        // Reset Search Button in Empty Search State
        binding.btnResetSearch.setOnClickListener {
            binding.etSearchTransactions.text?.clear()
        }
    }

    private fun clearSearchSafely() {
        val editable = binding.etSearchTransactions.text
        if (!editable.isNullOrEmpty()) {
            suppressSearchListener = true
            editable.clear()
            suppressSearchListener = false
            binding.btnClearSearch.visibility = View.GONE
        }
    }

    private fun resetScrollPosition() {
        binding.appBarDashboard.setExpanded(true, false)
        binding.rvExpenses.scrollToPosition(0)
    }

    private fun switchPeriod(targetPeriod: ViewPeriod) {
        if (currentPeriod == targetPeriod) return
        currentPeriod = targetPeriod
        clearSearchSafely()
        updateTabSelectionUI()
        resetScrollPosition()
        loadExpenses()
    }

    private fun navigatePeriod(direction: Int) {
        when (currentPeriod) {
            ViewPeriod.DAILY -> calendar.add(Calendar.DAY_OF_YEAR, direction)
            ViewPeriod.MONTHLY -> calendar.add(Calendar.MONTH, direction)
            ViewPeriod.YEARLY -> calendar.add(Calendar.YEAR, direction)
        }
        clearSearchSafely()
        resetScrollPosition()
        loadExpenses()
    }

    private fun updateTabSelectionUI() {
        binding.tabDaily.background = if (currentPeriod == ViewPeriod.DAILY) selectedTabBg else null
        binding.tabDaily.setTextColor(if (currentPeriod == ViewPeriod.DAILY) selectedTabTextColor else unselectedTabTextColor)

        binding.tabMonthly.background = if (currentPeriod == ViewPeriod.MONTHLY) selectedTabBg else null
        binding.tabMonthly.setTextColor(if (currentPeriod == ViewPeriod.MONTHLY) selectedTabTextColor else unselectedTabTextColor)

        binding.tabYearly.background = if (currentPeriod == ViewPeriod.YEARLY) selectedTabBg else null
        binding.tabYearly.setTextColor(if (currentPeriod == ViewPeriod.YEARLY) selectedTabTextColor else unselectedTabTextColor)
    }

    private fun getDateRange(): Triple<Long, Long, String> {
        return getPeriodDateRange(calendar, currentPeriod)
    }

    private fun getMonthColor(monthIndex: Int): Int {
        return MONTH_COLORS[monthIndex % MONTH_COLORS.size]
    }

    private fun loadExpenses() {
        val requestId = loadGeneration.incrementAndGet()
        val periodSnapshot = currentPeriod
        val (startTime, endTime, periodTitle) = getPeriodDateRange(calendar, periodSnapshot)
        val yearSnapshot = calendar.get(Calendar.YEAR)
        val daysInMonthSnapshot = calendar.getActualMaximum(Calendar.DAY_OF_MONTH)
        val currencySymbol = CurrencyManager.getCurrencySymbol(this)
        val isGroupedMonthly = CurrencyManager.isGroupByDateEnabled(this)

        // Update period title and period-specific card visibility immediately for zero-lag response
        binding.tvCurrentPeriodTitle.text = periodTitle
        if (periodSnapshot != ViewPeriod.YEARLY) {
            binding.cardMonthlyBreakdown.visibility = View.GONE
        }
        if (periodSnapshot == ViewPeriod.DAILY) {
            binding.layoutAverageMetric.visibility = View.GONE
        }

        backgroundExecutor.execute {
            if (requestId != loadGeneration.get()) return@execute

            val expenses = dbHelper.getExpensesByDateRange(startTime, endTime)
            if (requestId != loadGeneration.get()) return@execute

            val summaries = dbHelper.getCategorySummaryFromExpenses(expenses)
            val monthlySummaries = if (periodSnapshot == ViewPeriod.YEARLY) {
                dbHelper.getMonthlySummaryForYear(yearSnapshot, expenses)
            } else {
                emptyList()
            }

            val shouldGroup = (periodSnapshot == ViewPeriod.MONTHLY && isGroupedMonthly)
            val prebuiltDisplayItems = ExpenseAdapter.buildDisplayItems(expenses, shouldGroup)

            if (requestId != loadGeneration.get()) return@execute

            mainHandler.post {
                if (isDestroyed || isFinishing || requestId != loadGeneration.get()) return@post
                applyLoadedExpenses(
                    period = periodSnapshot,
                    expenses = expenses,
                    summaries = summaries,
                    monthlySummaries = monthlySummaries,
                    prebuiltDisplayItems = prebuiltDisplayItems,
                    daysInMonth = daysInMonthSnapshot,
                    currencySymbol = currencySymbol,
                    isGroupedMonthly = isGroupedMonthly
                )
            }
        }
    }

    private fun applyLoadedExpenses(
        period: ViewPeriod,
        expenses: List<Expense>,
        summaries: List<CategorySummary>,
        monthlySummaries: List<MonthSummary>,
        prebuiltDisplayItems: List<TransactionListItem>,
        daysInMonth: Int,
        currencySymbol: String,
        isGroupedMonthly: Boolean
    ) {
        currentPeriodExpenses = expenses

        val totalAmount = expenses.sumOf { it.amount }
        binding.tvTotalAmount.text = CurrencyManager.formatAmountWithSymbol(currencySymbol, totalAmount)
        binding.tvTotalAmount.setTextColor(totalSpentRedColor)
        binding.tvTransactionCount.text = "${expenses.size} records"

        val topCategory = summaries.firstOrNull()?.category ?: "None"
        binding.tvTopCategory.text = topCategory

        // Configure Average Metric in Monthly (Average/Day) and Yearly (Average/Month)
        when (period) {
            ViewPeriod.DAILY -> {
                binding.layoutAverageMetric.visibility = View.GONE
            }
            ViewPeriod.MONTHLY -> {
                binding.layoutAverageMetric.visibility = View.VISIBLE
                binding.tvAverageLabel.text = getString(R.string.average_per_day)
                val avgPerDay = if (daysInMonth > 0) totalAmount / daysInMonth else 0.0
                binding.tvAverageAmount.text = CurrencyManager.formatAmountWithSymbol(currencySymbol, avgPerDay)
            }
            ViewPeriod.YEARLY -> {
                binding.layoutAverageMetric.visibility = View.VISIBLE
                binding.tvAverageLabel.text = getString(R.string.average_per_month)
                val avgPerMonth = totalAmount / 12.0
                binding.tvAverageAmount.text = CurrencyManager.formatAmountWithSymbol(currencySymbol, avgPerMonth)
            }
        }

        // Configure Group View Toggle Button in Monthly view
        if (period == ViewPeriod.MONTHLY && expenses.isNotEmpty()) {
            binding.btnToggleGroupView.visibility = View.VISIBLE
            if (isGroupedMonthly) {
                binding.btnToggleGroupView.text = "Grouped by Date"
                binding.btnToggleGroupView.setBackgroundResource(R.drawable.bg_month_badge_active)
                binding.btnToggleGroupView.setTextColor(primaryColor)
            } else {
                binding.btnToggleGroupView.text = "Flat List"
                binding.btnToggleGroupView.setBackgroundResource(R.drawable.bg_month_badge)
                binding.btnToggleGroupView.setTextColor(unselectedTabTextColor)
            }
        } else {
            binding.btnToggleGroupView.visibility = View.GONE
        }

        renderCategoryBreakdown(summaries, currencySymbol)
        renderMonthlyBreakdown(period, monthlySummaries, currencySymbol)

        val currentQuery = binding.etSearchTransactions.text?.toString()?.trim() ?: ""
        filterAndDisplayTransactions(
            precomputedDisplayItems = if (currentQuery.isEmpty()) prebuiltDisplayItems else null
        )
    }

    private fun renderCategoryBreakdown(
        summaries: List<CategorySummary>,
        currencySymbol: String
    ) {
        val neededCatCount = summaries.size
        val currentCatChildCount = binding.layoutCategoryList.childCount
        if (neededCatCount > 0) {
            binding.cardCategoryBreakdown.visibility = View.VISIBLE
            if (currentCatChildCount > neededCatCount) {
                binding.layoutCategoryList.removeViews(neededCatCount, currentCatChildCount - neededCatCount)
            }
            val pillRadius = ExpenseAdapter.dpToPx(this, 6f)
            for (i in 0 until neededCatCount) {
                val summary = summaries[i]
                val itemBinding = if (i < currentCatChildCount) {
                    ItemCategorySummaryBinding.bind(binding.layoutCategoryList.getChildAt(i))
                } else {
                    val inflated = ItemCategorySummaryBinding.inflate(
                        layoutInflater,
                        binding.layoutCategoryList,
                        false
                    )
                    binding.layoutCategoryList.addView(inflated.root)
                    inflated
                }
                val catColor = ExpenseAdapter.getCategoryColor(summary.category)

                itemBinding.tvCategoryName.text = summary.category
                itemBinding.tvCategoryPercent.text = String.format(Locale.US, "%.1f%%", summary.percentage)
                itemBinding.tvCategoryAmount.text = CurrencyManager.formatAmountWithSymbol(currencySymbol, summary.totalAmount)
                itemBinding.progressCategory.progress = summary.percentage.toInt().coerceAtLeast(1)

                val dotDrawable = (itemBinding.viewCategoryDot.background as? GradientDrawable)
                    ?: GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        itemBinding.viewCategoryDot.background = this
                    }
                dotDrawable.setColor(catColor)

                val pillBg = (itemBinding.tvCategoryPercent.background as? GradientDrawable)
                    ?: GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = pillRadius
                        itemBinding.tvCategoryPercent.background = this
                    }
                pillBg.setColor(ExpenseAdapter.getTintedColor(catColor, 0.16f))
                itemBinding.tvCategoryPercent.setTextColor(catColor)

                itemBinding.progressCategory.progressTintList = ColorStateList.valueOf(catColor)
            }
        } else {
            binding.layoutCategoryList.removeAllViews()
            binding.cardCategoryBreakdown.visibility = View.GONE
        }
    }

    private fun renderMonthlyBreakdown(
        period: ViewPeriod,
        monthlySummaries: List<MonthSummary>,
        currencySymbol: String
    ) {
        if (period != ViewPeriod.YEARLY) {
            binding.cardMonthlyBreakdown.visibility = View.GONE
            return
        }

        val hasYearlyExpenses = monthlySummaries.any { it.totalAmount > 0.0 }
        if (!hasYearlyExpenses) {
            binding.cardMonthlyBreakdown.visibility = View.GONE
            return
        }

        binding.cardMonthlyBreakdown.visibility = View.VISIBLE
        val activeMonthsCount = monthlySummaries.count { it.totalAmount > 0.0 }
        binding.tvMonthlyBreakdownSubtitle.text = "$activeMonthsCount active month${if (activeMonthsCount > 1) "s" else ""}"

        val maxMonthAmount = monthlySummaries.maxOfOrNull { it.totalAmount }?.takeIf { it > 0.0 } ?: 1.0
        val currentMonthChildCount = binding.layoutMonthlyList.childCount
        val badgeRadius = ExpenseAdapter.dpToPx(this, 12f)
        val badgeStroke = ExpenseAdapter.dpToPx(this, 1.5f).toInt()
        val pctRadius = ExpenseAdapter.dpToPx(this, 6f)
        val highlightRadius = ExpenseAdapter.dpToPx(this, 4f)
        val highlightStroke = ExpenseAdapter.dpToPx(this, 1f).toInt()

        for (m in 0..11) {
            val monthSummary = monthlySummaries[m]
            val itemBinding = if (m < currentMonthChildCount) {
                ItemMonthSummaryBinding.bind(binding.layoutMonthlyList.getChildAt(m))
            } else {
                val inflated = ItemMonthSummaryBinding.inflate(
                    layoutInflater,
                    binding.layoutMonthlyList,
                    false
                )
                inflated.root.tag = monthSummary.monthIndex
                inflated.root.setOnClickListener { clickedView ->
                    val targetMonth = clickedView.tag as? Int ?: return@setOnClickListener
                    calendar.set(Calendar.MONTH, targetMonth)
                    switchPeriod(ViewPeriod.MONTHLY)
                }
                binding.layoutMonthlyList.addView(inflated.root)
                inflated
            }

            itemBinding.root.tag = monthSummary.monthIndex
            val monthColor = getMonthColor(monthSummary.monthIndex)
            itemBinding.tvMonthBadge.text = monthSummary.monthShortName
            itemBinding.tvMonthName.text = monthSummary.monthName

            if (monthSummary.totalAmount > 0.0) {
                val isTopMonth = (monthSummary.totalAmount == maxMonthAmount && maxMonthAmount > 0.0 && activeMonthsCount > 1)
                if (isTopMonth) {
                    itemBinding.tvMonthHighlight.visibility = View.VISIBLE
                    val goldDrawable = (itemBinding.tvMonthHighlight.background as? GradientDrawable)
                        ?: GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            cornerRadius = highlightRadius
                            setColor(0x33FBBF24)
                            setStroke(highlightStroke, 0xFFFBBF24.toInt())
                            itemBinding.tvMonthHighlight.background = this
                        }
                    itemBinding.tvMonthHighlight.background = goldDrawable
                } else {
                    itemBinding.tvMonthHighlight.visibility = View.GONE
                }

                val badgeBg = (itemBinding.tvMonthBadge.background as? GradientDrawable)
                    ?: GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = badgeRadius
                        itemBinding.tvMonthBadge.background = this
                    }
                badgeBg.setColor(ExpenseAdapter.getTintedColor(monthColor, 0.18f))
                badgeBg.setStroke(badgeStroke, monthColor)
                itemBinding.tvMonthBadge.setTextColor(monthColor)

                itemBinding.tvMonthAmount.text = CurrencyManager.formatAmountWithSymbol(currencySymbol, monthSummary.totalAmount)
                itemBinding.tvMonthAmount.setTextColor(textPrimaryColor)

                itemBinding.tvMonthPercent.text = String.format(Locale.US, "%.1f%%", monthSummary.percentage)
                val pctBg = (itemBinding.tvMonthPercent.background as? GradientDrawable)
                    ?: GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = pctRadius
                        itemBinding.tvMonthPercent.background = this
                    }
                pctBg.setColor(ExpenseAdapter.getTintedColor(monthColor, 0.16f))
                itemBinding.tvMonthPercent.setTextColor(monthColor)

                itemBinding.tvMonthCount.text = "${monthSummary.transactionCount} transaction${if (monthSummary.transactionCount > 1) "s" else ""}"

                val progressPct = ((monthSummary.totalAmount / maxMonthAmount) * 100).toInt().coerceIn(5, 100)
                itemBinding.progressMonth.progress = progressPct
                itemBinding.progressMonth.progressTintList = ColorStateList.valueOf(monthColor)

                itemBinding.ivMonthArrow.imageTintList = ColorStateList.valueOf(monthColor)
                itemBinding.ivMonthArrow.alpha = 0.85f
            } else {
                itemBinding.tvMonthHighlight.visibility = View.GONE
                itemBinding.tvMonthBadge.setBackgroundResource(R.drawable.bg_month_badge)
                itemBinding.tvMonthBadge.setTextColor(textMutedColor)
                itemBinding.tvMonthAmount.text = CurrencyManager.formatAmountWithSymbol(currencySymbol, 0.0)
                itemBinding.tvMonthAmount.setTextColor(textMutedColor)
                itemBinding.tvMonthPercent.text = "0%"
                itemBinding.tvMonthPercent.background = null
                itemBinding.tvMonthPercent.setTextColor(textMutedColor)
                itemBinding.tvMonthCount.text = getString(R.string.no_expenses_month)
                itemBinding.progressMonth.progress = 0
                itemBinding.ivMonthArrow.imageTintList = null
                itemBinding.ivMonthArrow.alpha = 0.25f
            }
        }
    }

    private fun filterAndDisplayTransactions(
        precomputedDisplayItems: List<TransactionListItem>? = null
    ) {
        val query = binding.etSearchTransactions.text?.toString()?.trim() ?: ""
        val isSearchApplicable = (currentPeriod == ViewPeriod.MONTHLY || currentPeriod == ViewPeriod.YEARLY)

        // Show/hide search input bar in Monthly & Yearly views
        if (isSearchApplicable && currentPeriodExpenses.isNotEmpty()) {
            binding.layoutTransactionSearch.visibility = View.VISIBLE
        } else {
            binding.layoutTransactionSearch.visibility = View.GONE
        }

        // Toggle clear 'X' icon
        binding.btnClearSearch.visibility = if (query.isNotEmpty()) View.VISIBLE else View.GONE

        // Filter transaction records
        val filteredExpenses = if (isSearchApplicable && query.isNotEmpty()) {
            currentPeriodExpenses.filter { matchesSearch(it, query) }
        } else {
            currentPeriodExpenses
        }

        // Update Transactions header count
        if (isSearchApplicable && query.isNotEmpty()) {
            binding.tvTransactionsHeader.text = "Transactions (${filteredExpenses.size} of ${currentPeriodExpenses.size})"
        } else {
            binding.tvTransactionsHeader.text = "Transactions (${currentPeriodExpenses.size})"
        }

        // Handle Empty state vs Search empty state vs RecyclerView
        if (currentPeriodExpenses.isEmpty()) {
            binding.scrollEmptyStates.visibility = View.VISIBLE
            binding.layoutEmptyState.visibility = View.VISIBLE
            binding.layoutSearchEmptyState.visibility = View.GONE
            binding.rvExpenses.visibility = View.GONE
        } else if (filteredExpenses.isEmpty()) {
            binding.scrollEmptyStates.visibility = View.VISIBLE
            binding.layoutEmptyState.visibility = View.GONE
            binding.layoutSearchEmptyState.visibility = View.VISIBLE
            binding.tvSearchEmptyQuery.text = "No records match \"$query\""
            binding.rvExpenses.visibility = View.GONE
        } else {
            binding.scrollEmptyStates.visibility = View.GONE
            binding.layoutEmptyState.visibility = View.GONE
            binding.layoutSearchEmptyState.visibility = View.GONE
            binding.rvExpenses.visibility = View.VISIBLE

            val currencySymbol = CurrencyManager.getCurrencySymbol(this)
            if (precomputedDisplayItems != null) {
                expenseAdapter.submitPrebuiltList(precomputedDisplayItems, currency = currencySymbol)
            } else {
                val shouldGroup = (currentPeriod == ViewPeriod.MONTHLY && CurrencyManager.isGroupByDateEnabled(this))
                expenseAdapter.updateList(filteredExpenses, groupByDate = shouldGroup, currency = currencySymbol)
            }
        }
    }

    private fun showAddOrEditExpenseDialog(existingExpense: Expense? = null) {
        val isEditMode = existingExpense != null
        val dialogBinding = DialogAddExpenseBinding.inflate(layoutInflater)
        val dialog = AlertDialog.Builder(this)
            .setView(dialogBinding.root)
            .create()

        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        // Set Title & Button text
        dialogBinding.tvDialogTitle.text = if (isEditMode) {
            getString(R.string.dialog_edit_title)
        } else {
            getString(R.string.dialog_add_title)
        }
        dialogBinding.btnSaveExpense.text = if (isEditMode) {
            getString(R.string.btn_update)
        } else {
            getString(R.string.btn_save)
        }

        // Set amount label with current currency
        val currencySymbol = CurrencyManager.getCurrencySymbol(this)
        dialogBinding.tvLabelAmount.text = "Amount ($currencySymbol)"

        // Setup Spinners
        val catAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, categories)
        dialogBinding.spinnerCategory.adapter = catAdapter

        val payAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, paymentMethods)
        dialogBinding.spinnerPaymentMethod.adapter = payAdapter

        // Setup Autocomplete Intellisense Dropdowns
        setupIntellisenseDropdowns(dialogBinding)

        // Date selection:
        // When navigating daily-wise, clicking + automatically captures that active viewed date
        val expenseCalendar = Calendar.getInstance()
        if (existingExpense != null) {
            expenseCalendar.timeInMillis = existingExpense.date
        } else if (currentPeriod == ViewPeriod.DAILY) {
            expenseCalendar.set(Calendar.YEAR, calendar.get(Calendar.YEAR))
            expenseCalendar.set(Calendar.MONTH, calendar.get(Calendar.MONTH))
            expenseCalendar.set(Calendar.DAY_OF_MONTH, calendar.get(Calendar.DAY_OF_MONTH))
        }

        val dateFormat = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
        dialogBinding.btnPickDate.text = dateFormat.format(expenseCalendar.time)

        dialogBinding.btnPickDate.setOnClickListener {
            DatePickerDialog(
                this,
                { _, year, month, dayOfMonth ->
                    expenseCalendar.set(Calendar.YEAR, year)
                    expenseCalendar.set(Calendar.MONTH, month)
                    expenseCalendar.set(Calendar.DAY_OF_MONTH, dayOfMonth)
                    dialogBinding.btnPickDate.text = dateFormat.format(expenseCalendar.time)
                },
                expenseCalendar.get(Calendar.YEAR),
                expenseCalendar.get(Calendar.MONTH),
                expenseCalendar.get(Calendar.DAY_OF_MONTH)
            ).show()
        }

        // Pre-fill fields if in Edit mode
        if (existingExpense != null) {
            dialogBinding.etExpenseAmount.setText(
                if (existingExpense.amount % 1.0 == 0.0) {
                    existingExpense.amount.toInt().toString()
                } else {
                    String.format(Locale.US, "%.2f", existingExpense.amount)
                }
            )
            dialogBinding.etExpenseTitle.setText(existingExpense.title)
            dialogBinding.etExpenseNotes.setText(existingExpense.notes)

            val catPos = categories.indexOf(existingExpense.category)
            if (catPos >= 0) dialogBinding.spinnerCategory.setSelection(catPos)

            val payPos = paymentMethods.indexOf(existingExpense.paymentMethod)
            if (payPos >= 0) dialogBinding.spinnerPaymentMethod.setSelection(payPos)
        }

        dialogBinding.btnCancelExpense.setOnClickListener {
            dialog.dismiss()
        }

        dialogBinding.btnSaveExpense.setOnClickListener {
            val amountStr = dialogBinding.etExpenseAmount.text.toString().trim()
            val title = dialogBinding.etExpenseTitle.text.toString().trim()
            val category = dialogBinding.spinnerCategory.selectedItem.toString()
            val payment = dialogBinding.spinnerPaymentMethod.selectedItem.toString()
            val notes = dialogBinding.etExpenseNotes.text.toString().trim()

            if (amountStr.isEmpty()) {
                dialogBinding.etExpenseAmount.error = "Please enter an amount"
                return@setOnClickListener
            }

            val amount = amountStr.toDoubleOrNull()
            if (amount == null || amount <= 0.0) {
                dialogBinding.etExpenseAmount.error = "Invalid amount"
                return@setOnClickListener
            }

            if (title.isEmpty()) {
                dialogBinding.etExpenseTitle.error = "Please enter description"
                return@setOnClickListener
            }

            if (existingExpense != null) {
                val updatedExpense = existingExpense.copy(
                    title = title,
                    amount = amount,
                    category = category,
                    date = expenseCalendar.timeInMillis,
                    paymentMethod = payment,
                    notes = notes
                )
                dbHelper.updateExpense(updatedExpense)
                Toast.makeText(this, getString(R.string.expense_updated), Toast.LENGTH_SHORT).show()
            } else {
                val newExpense = Expense(
                    title = title,
                    amount = amount,
                    category = category,
                    date = expenseCalendar.timeInMillis,
                    paymentMethod = payment,
                    notes = notes
                )
                dbHelper.insertExpense(newExpense)
                Toast.makeText(this, "Expense recorded successfully", Toast.LENGTH_SHORT).show()
            }

            dialog.dismiss()
            loadExpenses()
        }

        dialog.show()
    }

    private fun setupIntellisenseDropdowns(dialogBinding: DialogAddExpenseBinding) {
        val defaultTitles = listOf(
            "Morning Coffee & Croissant",
            "Metro Train Card Recharge",
            "Grocery Market",
            "High Speed Internet Bill",
            "Cinema Tickets & Snacks",
            "Pharmacy & Vitamins",
            "Summer Casual Shirt",
            "Car Petrol Refuel",
            "Dinner with Family",
            "Office Lunch",
            "Mobile Phone Recharge",
            "Electricity Bill",
            "Gym Membership",
            "Uber Ride",
            "Amazon Shopping",
            "Flight Booking",
            "Book Store"
        )
        val titleSuggestions = (dbHelper.getDistinctTitles() + defaultTitles).distinct()
        val titleAdapter = SubstringAutoCompleteAdapter(
            this,
            R.layout.item_dropdown_suggestion,
            R.id.tvSuggestion,
            titleSuggestions
        )
        dialogBinding.etExpenseTitle.setAdapter(titleAdapter)
        dialogBinding.etExpenseTitle.threshold = 1
        dialogBinding.etExpenseTitle.setOnClickListener {
            if (dialogBinding.etExpenseTitle.text.isNotEmpty()) {
                dialogBinding.etExpenseTitle.showDropDown()
            }
        }

        // Auto-select corresponding category when picking a suggestion
        dialogBinding.etExpenseTitle.setOnItemClickListener { parent, _, position, _ ->
            val selectedTitle = parent.getItemAtPosition(position) as? String
            selectedTitle?.let { title ->
                getSuggestedCategory(title)?.let { suggestedCat ->
                    val catIndex = categories.indexOf(suggestedCat)
                    if (catIndex >= 0) {
                        dialogBinding.spinnerCategory.setSelection(catIndex)
                    }
                }
            }
        }

        val defaultNotes = listOf(
            "Bakery downtown",
            "Weekly commute",
            "Produce & dairy",
            "Monthly fiber plan",
            "Weekend movie with friends",
            "Prescription refill",
            "Weekend mall sale",
            "Full tank",
            "Paid via credit card",
            "Split with colleagues",
            "Monthly subscription",
            "Reimbursement pending",
            "Emergency expense",
            "Personal care"
        )
        val noteSuggestions = (dbHelper.getDistinctNotes() + defaultNotes).distinct()
        val noteAdapter = SubstringAutoCompleteAdapter(
            this,
            R.layout.item_dropdown_suggestion,
            R.id.tvSuggestion,
            noteSuggestions
        )
        dialogBinding.etExpenseNotes.setAdapter(noteAdapter)
        dialogBinding.etExpenseNotes.threshold = 1
        dialogBinding.etExpenseNotes.setOnClickListener {
            if (dialogBinding.etExpenseNotes.text.isNotEmpty()) {
                dialogBinding.etExpenseNotes.showDropDown()
            }
        }
    }

    private fun getSuggestedCategory(title: String): String? {
        val lower = title.lowercase(Locale.ROOT)
        return when {
            lower.contains("coffee") || lower.contains("dinner") || lower.contains("lunch") ||
                lower.contains("restaurant") || lower.contains("cafe") || lower.contains("food") ||
                lower.contains("snack") || lower.contains("bakery") -> "Food & Dining"
            lower.contains("metro") || lower.contains("train") || lower.contains("fuel") ||
                lower.contains("petrol") || lower.contains("diesel") || lower.contains("uber") ||
                lower.contains("cab") || lower.contains("bus") || lower.contains("commute") -> "Transportation"
            lower.contains("grocer") || lower.contains("supermarket") || lower.contains("market") ||
                lower.contains("produce") || lower.contains("milk") || lower.contains("dairy") -> "Groceries"
            lower.contains("bill") || lower.contains("internet") || lower.contains("electric") ||
                lower.contains("recharge") || lower.contains("water") || lower.contains("wifi") -> "Bills & Utilities"
            lower.contains("cinema") || lower.contains("movie") || lower.contains("game") ||
                lower.contains("netflix") || lower.contains("concert") -> "Entertainment"
            lower.contains("pharmacy") || lower.contains("medicine") || lower.contains("doctor") ||
                lower.contains("hospital") || lower.contains("vitamin") || lower.contains("health") -> "Health"
            lower.contains("shirt") || lower.contains("shoes") || lower.contains("amazon") ||
                lower.contains("mall") || lower.contains("shopping") || lower.contains("clothes") -> "Shopping"
            else -> null
        }
    }

    private fun confirmDeleteExpense(expense: Expense) {
        AlertDialog.Builder(this)
            .setTitle("Delete Expense")
            .setMessage("Are you sure you want to remove '${expense.title}'?")
            .setPositiveButton("Delete") { _, _ ->
                dbHelper.deleteExpense(expense.id)
                loadExpenses()
                Toast.makeText(this, "Expense removed", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun exportPdfReport() {
        val (startTime, endTime, periodTitle) = if (currentPeriod == ViewPeriod.YEARLY) {
            getPeriodDateRange(calendar, ViewPeriod.YEARLY)
        } else {
            getMonthDateRange(calendar)
        }
        val expenses = dbHelper.getExpensesByDateRange(startTime, endTime)
        val summaries = dbHelper.getCategorySummaryFromExpenses(expenses)

        if (expenses.isEmpty()) {
            Toast.makeText(this, "No expenses to export for $periodTitle", Toast.LENGTH_SHORT).show()
            return
        }

        try {
            val file = PdfReportExporter.exportToPdf(this, periodTitle, expenses, summaries)
            Toast.makeText(
                this,
                "PDF generated for $periodTitle (${expenses.size} transaction${if (expenses.size == 1) "" else "s"})",
                Toast.LENGTH_SHORT
            ).show()
            PdfReportExporter.openOrSharePdf(this, file)
        } catch (e: Exception) {
            Toast.makeText(this, "Error generating PDF: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun exportExcelReport() {
        val (startTime, endTime, periodTitle) = getDateRange()
        val expenses = dbHelper.getExpensesByDateRange(startTime, endTime)
        val summaries = dbHelper.getCategorySummary(startTime, endTime)

        if (expenses.isEmpty()) {
            Toast.makeText(this, "No expenses to export for $periodTitle", Toast.LENGTH_SHORT).show()
            return
        }

        try {
            val file = ExcelCsvExporter.exportToExcelCsv(this, periodTitle, expenses, summaries)
            Toast.makeText(this, "Excel report generated: ${file.name}", Toast.LENGTH_SHORT).show()
            ExcelCsvExporter.openOrShareCsv(this, file)
        } catch (e: Exception) {
            Toast.makeText(this, "Error generating Excel report: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun showSettingsDialog() {
        val dialogBinding = DialogSettingsBinding.inflate(layoutInflater)
        val dialog = AlertDialog.Builder(this)
            .setView(dialogBinding.root)
            .create()

        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        var selectedCurrency = CurrencyManager.getCurrencySymbol(this)
        var isGroupEnabled = CurrencyManager.isGroupByDateEnabled(this)

        fun updateCurrencyUI() {
            if (selectedCurrency == CurrencyManager.CURRENCY_DOLLAR) {
                dialogBinding.cardCurrencyDollar.setBackgroundResource(R.drawable.bg_card_selected)
                dialogBinding.ivCheckDollar.visibility = View.VISIBLE
                dialogBinding.cardCurrencyRupee.setBackgroundResource(R.drawable.bg_card)
                dialogBinding.ivCheckRupee.visibility = View.GONE
            } else {
                dialogBinding.cardCurrencyDollar.setBackgroundResource(R.drawable.bg_card)
                dialogBinding.ivCheckDollar.visibility = View.GONE
                dialogBinding.cardCurrencyRupee.setBackgroundResource(R.drawable.bg_card_selected)
                dialogBinding.ivCheckRupee.visibility = View.VISIBLE
            }
        }

        updateCurrencyUI()

        dialogBinding.cardCurrencyDollar.setOnClickListener {
            selectedCurrency = CurrencyManager.CURRENCY_DOLLAR
            updateCurrencyUI()
        }

        dialogBinding.cardCurrencyRupee.setOnClickListener {
            selectedCurrency = CurrencyManager.CURRENCY_RUPEE
            updateCurrencyUI()
        }

        dialogBinding.switchGroupByDate.isChecked = isGroupEnabled
        dialogBinding.switchGroupByDate.setOnCheckedChangeListener { _, isChecked ->
            isGroupEnabled = isChecked
        }

        dialogBinding.btnCloseSettings.setOnClickListener {
            dialog.dismiss()
        }

        dialogBinding.cardSettingsImportCsv.setOnClickListener {
            dialog.dismiss()
            showImportMenu(binding.btnImportCsv)
        }

        dialogBinding.btnChangePassword.setOnClickListener {
            dialog.dismiss()
            val intent = Intent(this, ChangePinActivity::class.java)
            startActivity(intent)
        }

        dialogBinding.btnLockApp.setOnClickListener {
            dialog.dismiss()
            val intent = Intent(this, AuthActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            }
            startActivity(intent)
            finish()
        }

        dialogBinding.btnApplySettings.setOnClickListener {
            CurrencyManager.setCurrencySymbol(this, selectedCurrency)
            CurrencyManager.setGroupByDateEnabled(this, isGroupEnabled)
            dialog.dismiss()

            loadExpenses()
            val currencyName = if (selectedCurrency == CurrencyManager.CURRENCY_RUPEE) "Indian Rupee (₹)" else "US Dollar ($)"
            Toast.makeText(this, "Currency set to $currencyName", Toast.LENGTH_SHORT).show()
        }

        dialog.show()
    }

    private fun showImportMenu(anchorView: View) {
        val popup = PopupMenu(this, anchorView)
        popup.menuInflater.inflate(R.menu.menu_import, popup.menu)
        try {
            val fieldMPopup = PopupMenu::class.java.getDeclaredField("mPopup")
            fieldMPopup.isAccessible = true
            val mPopup = fieldMPopup.get(popup)
            mPopup.javaClass.getDeclaredMethod("setForceShowIcon", Boolean::class.java).invoke(mPopup, true)
        } catch (_: Exception) {}

        popup.setOnMenuItemClickListener { menuItem ->
            when (menuItem.itemId) {
                R.id.action_download_sample_csv -> {
                    downloadSampleCsv()
                    true
                }
                R.id.action_import_csv -> {
                    launchCsvPicker()
                    true
                }
                else -> false
            }
        }
        popup.show()
    }

    private fun downloadSampleCsv() {
        try {
            val sampleFile = CsvImporter.generateSampleCsv(this)
            Toast.makeText(this, "Sample CSV template downloaded", Toast.LENGTH_SHORT).show()
            CsvImporter.openOrShareSampleCsv(this, sampleFile)
        } catch (e: Exception) {
            Toast.makeText(this, "Failed to download sample CSV: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun showExportMenu(anchorView: View) {
        val popup = PopupMenu(this, anchorView)
        popup.menuInflater.inflate(R.menu.menu_export, popup.menu)
        try {
            val fieldMPopup = PopupMenu::class.java.getDeclaredField("mPopup")
            fieldMPopup.isAccessible = true
            val mPopup = fieldMPopup.get(popup)
            mPopup.javaClass.getDeclaredMethod("setForceShowIcon", Boolean::class.java).invoke(mPopup, true)
        } catch (_: Exception) {}

        popup.setOnMenuItemClickListener { menuItem ->
            when (menuItem.itemId) {
                R.id.action_export_pdf -> {
                    exportPdfReport()
                    true
                }
                R.id.action_export_excel -> {
                    exportExcelReport()
                    true
                }
                else -> false
            }
        }
        popup.show()
    }

    private fun launchCsvPicker() {
        try {
            importCsvLauncher.launch(
                arrayOf(
                    "text/csv",
                    "text/comma-separated-values",
                    "text/plain",
                    "application/vnd.ms-excel",
                    "application/csv",
                    "*/*"
                )
            )
        } catch (e: Exception) {
            Toast.makeText(this, "Unable to launch file selector: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun handleCsvImportUri(uri: Uri) {
        val result = CsvImporter.readAndParseCsv(this, uri)
        result.fold(
            onSuccess = { preview ->
                showImportConfirmationDialog(preview)
            },
            onFailure = { error ->
                AlertDialog.Builder(this)
                    .setTitle("Import Failed")
                    .setMessage(error.message ?: "Failed to read CSV file. Please make sure the file contains valid expense rows.")
                    .setPositiveButton("OK", null)
                    .show()
            }
        )
    }

    private fun showImportConfirmationDialog(preview: CsvImporter.ImportPreview) {
        val sb = StringBuilder()
        sb.append("File: ${preview.fileName}\n")
        sb.append("Total: ${preview.totalCount} transaction${if (preview.totalCount > 1) "s" else ""}\n")
        sb.append("Total Amount: ${CurrencyManager.formatAmount(this, preview.totalAmount)}\n\n")
        sb.append("Sample items:\n")
        for (item in preview.sampleItems) {
            sb.append("• ${item.title} — ${CurrencyManager.formatAmount(this, item.amount)} (${item.category})\n")
        }
        if (preview.totalCount > preview.sampleItems.size) {
            sb.append("... and ${preview.totalCount - preview.sampleItems.size} more\n")
        }
        sb.append("\nDo you want to import these transactions into your records?")

        AlertDialog.Builder(this)
            .setTitle("Import CSV Transactions")
            .setMessage(sb.toString())
            .setPositiveButton("Import All (${preview.totalCount})") { _, _ ->
                val count = dbHelper.insertExpenses(preview.expenses)
                loadExpenses()
                Toast.makeText(this, "Successfully imported $count transactions!", Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    companion object {
        private val MONTH_COLORS = intArrayOf(
            0xFF06B6D4.toInt(), // Jan: Cyan
            0xFFEC4899.toInt(), // Feb: Rose Pink
            0xFF10B981.toInt(), // Mar: Emerald
            0xFF14B8A6.toInt(), // Apr: Teal
            0xFFF59E0B.toInt(), // May: Golden Amber
            0xFFF97316.toInt(), // Jun: Sunset Orange
            0xFFE11D48.toInt(), // Jul: Crimson Red
            0xFF6366F1.toInt(), // Aug: Electric Indigo
            0xFF8B5CF6.toInt(), // Sep: Vivid Violet
            0xFFA855F7.toInt(), // Oct: Neon Purple
            0xFF3B82F6.toInt(), // Nov: Royal Blue
            0xFFEF4444.toInt()  // Dec: Coral Red
        )

        fun getPeriodDateRange(baseCalendar: Calendar, period: ViewPeriod): Triple<Long, Long, String> {
            val cal = baseCalendar.clone() as Calendar

            return when (period) {
                ViewPeriod.DAILY -> {
                    cal.set(Calendar.HOUR_OF_DAY, 0)
                    cal.set(Calendar.MINUTE, 0)
                    cal.set(Calendar.SECOND, 0)
                    cal.set(Calendar.MILLISECOND, 0)
                    val start = cal.timeInMillis

                    cal.set(Calendar.HOUR_OF_DAY, 23)
                    cal.set(Calendar.MINUTE, 59)
                    cal.set(Calendar.SECOND, 59)
                    cal.set(Calendar.MILLISECOND, 999)
                    val end = cal.timeInMillis

                    val titleFormat = SimpleDateFormat("EEEE, dd MMM yyyy", Locale.getDefault())
                    Triple(start, end, titleFormat.format(cal.time))
                }
                ViewPeriod.MONTHLY -> {
                    cal.set(Calendar.DAY_OF_MONTH, 1)
                    cal.set(Calendar.HOUR_OF_DAY, 0)
                    cal.set(Calendar.MINUTE, 0)
                    cal.set(Calendar.SECOND, 0)
                    cal.set(Calendar.MILLISECOND, 0)
                    val start = cal.timeInMillis

                    cal.set(Calendar.DAY_OF_MONTH, cal.getActualMaximum(Calendar.DAY_OF_MONTH))
                    cal.set(Calendar.HOUR_OF_DAY, 23)
                    cal.set(Calendar.MINUTE, 59)
                    cal.set(Calendar.SECOND, 59)
                    cal.set(Calendar.MILLISECOND, 999)
                    val end = cal.timeInMillis

                    val titleFormat = SimpleDateFormat("MMMM yyyy", Locale.getDefault())
                    Triple(start, end, titleFormat.format(cal.time))
                }
                ViewPeriod.YEARLY -> {
                    cal.set(Calendar.DAY_OF_YEAR, 1)
                    cal.set(Calendar.HOUR_OF_DAY, 0)
                    cal.set(Calendar.MINUTE, 0)
                    cal.set(Calendar.SECOND, 0)
                    cal.set(Calendar.MILLISECOND, 0)
                    val start = cal.timeInMillis

                    cal.set(Calendar.DAY_OF_YEAR, cal.getActualMaximum(Calendar.DAY_OF_YEAR))
                    cal.set(Calendar.HOUR_OF_DAY, 23)
                    cal.set(Calendar.MINUTE, 59)
                    cal.set(Calendar.SECOND, 59)
                    cal.set(Calendar.MILLISECOND, 999)
                    val end = cal.timeInMillis

                    val year = cal.get(Calendar.YEAR)
                    Triple(start, end, "Year $year")
                }
            }
        }

        fun getMonthDateRange(baseCalendar: Calendar): Triple<Long, Long, String> {
            return getPeriodDateRange(baseCalendar, ViewPeriod.MONTHLY)
        }

        fun matchesSearch(expense: Expense, query: String): Boolean {
            if (query.isBlank()) return true
            val q = query.trim().lowercase(Locale.ROOT)
            if (expense.title.lowercase(Locale.ROOT).contains(q)) return true
            if (expense.category.lowercase(Locale.ROOT).contains(q)) return true
            if (expense.notes.lowercase(Locale.ROOT).contains(q)) return true
            if (expense.paymentMethod.lowercase(Locale.ROOT).contains(q)) return true
            val amountStr = String.format(Locale.US, "%.2f", expense.amount)
            if (amountStr.contains(q)) return true
            return false
        }
    }
}
