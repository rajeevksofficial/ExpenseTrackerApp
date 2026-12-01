package com.expensetracker.app

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.expensetracker.app.databinding.ItemDateHeaderBinding
import com.expensetracker.app.databinding.ItemExpenseBinding
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class ExpenseAdapter(
    private var currencySymbol: String = "$",
    private val onEditClick: (Expense) -> Unit,
    private val onDeleteClick: (Expense) -> Unit
) : ListAdapter<TransactionListItem, RecyclerView.ViewHolder>(DIFF_CALLBACK) {

    private val fullDateFormat = SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault())
    private val timeFormat = SimpleDateFormat("hh:mm a", Locale.getDefault())

    fun updateList(
        expenses: List<Expense>,
        groupByDate: Boolean,
        currency: String
    ) {
        val items = buildDisplayItems(expenses, groupByDate)
        submitPrebuiltList(items, currency)
    }

    fun submitPrebuiltList(
        items: List<TransactionListItem>,
        currency: String
    ) {
        val currencyChanged = this.currencySymbol != currency
        this.currencySymbol = currency
        submitList(items) {
            if (currencyChanged) {
                notifyDataSetChanged()
            }
        }
    }

    override fun getItemViewType(position: Int): Int {
        return when (getItem(position)) {
            is TransactionListItem.DateHeader -> VIEW_TYPE_HEADER
            is TransactionListItem.ExpenseItem -> VIEW_TYPE_EXPENSE
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            VIEW_TYPE_HEADER -> {
                val binding = ItemDateHeaderBinding.inflate(inflater, parent, false)
                DateHeaderViewHolder(binding)
            }
            else -> {
                val binding = ItemExpenseBinding.inflate(inflater, parent, false)
                ExpenseViewHolder(binding)
            }
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is TransactionListItem.DateHeader -> (holder as DateHeaderViewHolder).bind(item)
            is TransactionListItem.ExpenseItem -> (holder as ExpenseViewHolder).bind(item)
        }
    }

    inner class DateHeaderViewHolder(private val binding: ItemDateHeaderBinding) :
        RecyclerView.ViewHolder(binding.root) {

        private val dateYellowColor = ContextCompat.getColor(binding.root.context, R.color.transaction_date_yellow)
        private val spentRedColor = ContextCompat.getColor(binding.root.context, R.color.total_spent_red)

        init {
            binding.tvDateHeaderTitle.setTextColor(dateYellowColor)
            binding.tvDateHeaderTotal.setTextColor(spentRedColor)
        }

        fun bind(header: TransactionListItem.DateHeader) {
            binding.tvDateHeaderTitle.text = header.dateTitle
            binding.tvDateHeaderCount.text = "${header.count} ${if (header.count == 1) "item" else "items"}"
            binding.tvDateHeaderTotal.text = String.format(Locale.US, "%s%.2f", currencySymbol, header.totalAmount)
        }
    }

    inner class ExpenseViewHolder(private val binding: ItemExpenseBinding) :
        RecyclerView.ViewHolder(binding.root) {

        private var boundExpense: Expense? = null
        private var lastCatColor: Int = 0
        private val dateYellowColor = ContextCompat.getColor(binding.root.context, R.color.transaction_date_yellow)
        private val avatarRadiusPx = dpToPx(binding.root.context, 12f)
        private val avatarStrokePx = dpToPx(binding.root.context, 1.5f).toInt()
        private val pillRadiusPx = dpToPx(binding.root.context, 6f)

        private val avatarBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = avatarRadiusPx
        }
        private val pillBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = pillRadiusPx
        }

        init {
            binding.tvExpenseDate.setTextColor(dateYellowColor)
            binding.layoutCategoryAvatar.background = avatarBg
            binding.tvExpenseCategory.background = pillBg

            binding.root.setOnClickListener {
                boundExpense?.let(onEditClick)
            }
            binding.btnEditExpense.setOnClickListener {
                boundExpense?.let(onEditClick)
            }
            binding.btnDeleteExpense.setOnClickListener {
                boundExpense?.let(onDeleteClick)
            }
            binding.root.setOnLongClickListener {
                boundExpense?.let(onDeleteClick)
                true
            }
        }

        fun bind(item: TransactionListItem.ExpenseItem) {
            val expense = item.expense
            boundExpense = expense

            binding.tvExpenseTitle.text = expense.title
            binding.tvExpenseCategory.text = expense.category
            binding.tvExpensePaymentMethod.text = getPaymentMethodWithIcon(expense.paymentMethod)

            binding.tvExpenseDate.text = if (item.isGrouped) {
                timeFormat.format(Date(expense.date))
            } else {
                fullDateFormat.format(Date(expense.date))
            }

            binding.tvExpenseAmount.text = String.format(Locale.US, "-%s%.2f", currencySymbol, expense.amount)

            val catColor = getCategoryColor(expense.category)
            if (catColor != lastCatColor) {
                lastCatColor = catColor
                avatarBg.setColor(getTintedColor(catColor, 0.18f))
                avatarBg.setStroke(avatarStrokePx, catColor)
                binding.tvCategoryInitial.setTextColor(catColor)

                pillBg.setColor(getTintedColor(catColor, 0.16f))
                binding.tvExpenseCategory.setTextColor(catColor)
            }
            binding.tvCategoryInitial.text = getCategoryInitial(expense.category)
        }
    }

    companion object {
        private const val VIEW_TYPE_HEADER = 0
        private const val VIEW_TYPE_EXPENSE = 1

        private const val COLOR_GROCERIES = 0xFF10B981.toInt()
        private const val COLOR_FOOD = 0xFFA86538.toInt()
        private const val COLOR_TRANSPORT = 0xFF0EA5E9.toInt()
        private const val COLOR_BILLS = 0xFFA855F7.toInt()
        private const val COLOR_ENTERTAIN = 0xFFEC4899.toInt()
        private const val COLOR_HEALTH = 0xFFEF4444.toInt()
        private const val COLOR_SHOPPING = 0xFFF59E0B.toInt()
        private const val COLOR_OTHER = 0xFF6366F1.toInt()

        private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<TransactionListItem>() {
            override fun areItemsTheSame(oldItem: TransactionListItem, newItem: TransactionListItem): Boolean {
                return when {
                    oldItem is TransactionListItem.DateHeader && newItem is TransactionListItem.DateHeader ->
                        oldItem.dateTitle == newItem.dateTitle
                    oldItem is TransactionListItem.ExpenseItem && newItem is TransactionListItem.ExpenseItem ->
                        oldItem.expense.id == newItem.expense.id
                    else -> false
                }
            }

            override fun areContentsTheSame(oldItem: TransactionListItem, newItem: TransactionListItem): Boolean {
                return oldItem == newItem
            }
        }

        fun buildDisplayItems(
            expenses: List<Expense>,
            groupByDate: Boolean
        ): List<TransactionListItem> {
            if (!groupByDate) {
                return expenses.map { TransactionListItem.ExpenseItem(it, isGrouped = false) }
            }

            val itemCal = Calendar.getInstance()
            val todayCal = Calendar.getInstance()
            val todayYear = todayCal.get(Calendar.YEAR)
            val todayDayOfYear = todayCal.get(Calendar.DAY_OF_YEAR)
            todayCal.add(Calendar.DAY_OF_YEAR, -1)
            val yesterdayYear = todayCal.get(Calendar.YEAR)
            val yesterdayDayOfYear = todayCal.get(Calendar.DAY_OF_YEAR)

            val grouped = LinkedHashMap<Int, MutableList<Expense>>()
            for (expense in expenses) {
                itemCal.timeInMillis = expense.date
                val key = (itemCal.get(Calendar.YEAR) * 10000) +
                    ((itemCal.get(Calendar.MONTH) + 1) * 100) +
                    itemCal.get(Calendar.DAY_OF_MONTH)
                grouped.getOrPut(key) { mutableListOf() }.add(expense)
            }

            val headerDateFormat = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
            val dayOfWeekFormat = SimpleDateFormat("EEEE", Locale.getDefault())

            val list = ArrayList<TransactionListItem>(expenses.size + grouped.size)
            for ((_, dayExpenses) in grouped) {
                val firstDate = dayExpenses.first().date
                itemCal.timeInMillis = firstDate
                val itemYear = itemCal.get(Calendar.YEAR)
                val itemDayOfYear = itemCal.get(Calendar.DAY_OF_YEAR)

                val dateObj = Date(firstDate)
                val dateStr = headerDateFormat.format(dateObj)
                val headerTitle = when {
                    itemYear == todayYear && itemDayOfYear == todayDayOfYear -> "Today • $dateStr"
                    itemYear == yesterdayYear && itemDayOfYear == yesterdayDayOfYear -> "Yesterday • $dateStr"
                    else -> "${dayOfWeekFormat.format(dateObj)}, $dateStr"
                }

                var dayTotal = 0.0
                for (expense in dayExpenses) {
                    dayTotal += expense.amount
                }

                list.add(
                    TransactionListItem.DateHeader(
                        dateTitle = headerTitle,
                        count = dayExpenses.size,
                        totalAmount = dayTotal
                    )
                )

                for (expense in dayExpenses) {
                    list.add(TransactionListItem.ExpenseItem(expense, isGrouped = true))
                }
            }
            return list
        }

        fun dpToPx(context: Context, dp: Float): Float = dp * context.resources.displayMetrics.density

        fun getTintedColor(color: Int, alphaPercent: Float): Int {
            val alpha = (255 * alphaPercent).toInt().coerceIn(0, 255)
            return (alpha shl 24) or (color and 0x00FFFFFF)
        }

        fun getCategoryColor(category: String): Int {
            val lower = category.lowercase(Locale.ROOT)
            return when {
                lower.contains("grocer") || lower.contains("market") -> COLOR_GROCERIES
                lower.contains("food") || lower.contains("dining") || lower.contains("restaurant") || lower.contains("cafe") -> COLOR_FOOD
                lower.contains("transport") || lower.contains("fuel") || lower.contains("uber") || lower.contains("metro") -> COLOR_TRANSPORT
                lower.contains("bill") || lower.contains("utilit") || lower.contains("electric") || lower.contains("internet") -> COLOR_BILLS
                lower.contains("entertain") || lower.contains("movie") || lower.contains("game") -> COLOR_ENTERTAIN
                lower.contains("health") || lower.contains("medic") || lower.contains("pharm") -> COLOR_HEALTH
                lower.contains("shop") || lower.contains("cloth") -> COLOR_SHOPPING
                else -> COLOR_OTHER
            }
        }

        fun getCategoryInitial(category: String): String {
            val clean = category.trim()
            val lower = clean.lowercase(Locale.ROOT)
            return when {
                lower.contains("grocer") -> "G"
                lower.contains("food") || lower.contains("dining") -> "F"
                lower.contains("transport") -> "T"
                lower.contains("bill") || lower.contains("utilit") -> "B"
                lower.contains("entertain") -> "E"
                lower.contains("health") -> "H"
                lower.contains("shop") -> "S"
                clean.isNotEmpty() -> clean.first().uppercase()
                else -> "•"
            }
        }

        fun getPaymentMethodWithIcon(method: String): String {
            val clean = method.trim()
            val lower = clean.lowercase(Locale.ROOT)
            return when {
                lower.contains("card") -> "💳 $clean"
                lower.contains("upi") -> "⚡ $clean"
                lower.contains("cash") -> "💵 $clean"
                lower.contains("net") || lower.contains("bank") -> "🏦 $clean"
                clean.isNotEmpty() -> clean
                else -> "Card"
            }
        }
    }
}
