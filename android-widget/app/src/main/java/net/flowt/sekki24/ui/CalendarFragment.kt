package net.flowt.sekki24.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.tabs.TabLayout
import net.flowt.sekki24.R
import net.flowt.sekki24.data.CalendarItemType
import net.flowt.sekki24.data.CalendarRepository
import net.flowt.sekki24.data.Season
import net.flowt.sekki24.databinding.FragmentCalendarBinding

class CalendarFragment : Fragment() {

    private var _binding: FragmentCalendarBinding? = null
    private val binding get() = _binding!!

    private data class RowItem(
        val type: CalendarItemType,
        val index: Int,
        val season: Season,
        val title: String,
        val subtitle: String,
        val period: String,
        val isToday: Boolean
    )

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentCalendarBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val repo = CalendarRepository.getInstance(requireContext())
        val today = repo.getTodayCalendar()

        val kouRows = repo.kouList.map { kou ->
            val sekki = repo.getSekkiForKou(kou)
            RowItem(
                type = CalendarItemType.KOU,
                index = kou.index,
                season = kou.season,
                title = kou.wamei,
                subtitle = "${kou.reading} ・ ${sekki.name} ${kou.phaseLabel}",
                period = kou.periodText,
                isToday = kou.index == today.kou.index
            )
        }

        val sekkiRows = repo.sekkiList.map { sekki ->
            RowItem(
                type = CalendarItemType.SEKKI,
                index = sekki.index,
                season = sekki.season,
                title = sekki.name,
                subtitle = "${sekki.reading} ・ ${sekki.season.label}",
                period = sekki.periodText,
                isToday = sekki.index == today.sekki.index
            )
        }

        val adapter = CalendarAdapter { item ->
            (activity as? MainActivity)?.openDetail(item.type, item.index)
        }
        val layoutManager = LinearLayoutManager(requireContext())
        binding.calendarRecycler.layoutManager = layoutManager
        binding.calendarRecycler.adapter = adapter

        binding.calendarTabs.addTab(binding.calendarTabs.newTab().setText("七十二候（72）"))
        binding.calendarTabs.addTab(binding.calendarTabs.newTab().setText("二十四節気（24）"))

        fun showRows(rows: List<RowItem>) {
            adapter.submitList(rows)
            val todayIdx = rows.indexOfFirst { it.isToday }
            if (todayIdx >= 0) {
                layoutManager.scrollToPositionWithOffset(todayIdx, 120)
            }
        }

        binding.calendarTabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                if (tab.position == 0) showRows(kouRows) else showRows(sekkiRows)
            }
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })

        showRows(kouRows)
    }

    private class CalendarAdapter(
        private val onClick: (RowItem) -> Unit
    ) : RecyclerView.Adapter<CalendarAdapter.VH>() {

        private var items: List<RowItem> = emptyList()

        fun submitList(newItems: List<RowItem>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_calendar_row, parent, false)
            return VH(view)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            holder.bind(items[position], onClick)
        }

        override fun getItemCount(): Int = items.size

        class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
            private val seasonBadge: TextView = itemView.findViewById(R.id.row_season_badge)
            private val title: TextView = itemView.findViewById(R.id.row_title)
            private val todayBadge: TextView = itemView.findViewById(R.id.row_today_badge)
            private val subtitle: TextView = itemView.findViewById(R.id.row_subtitle)
            private val period: TextView = itemView.findViewById(R.id.row_period)

            fun bind(item: RowItem, onClick: (RowItem) -> Unit) {
                seasonBadge.text = item.season.label
                seasonBadge.setBackgroundResource(
                    when (item.season) {
                        Season.SPRING -> R.drawable.bg_badge_spring
                        Season.SUMMER -> R.drawable.bg_badge_summer
                        Season.AUTUMN -> R.drawable.bg_badge_autumn
                        Season.WINTER -> R.drawable.bg_badge_winter
                    }
                )
                title.text = item.title
                subtitle.text = item.subtitle
                period.text = item.period
                todayBadge.visibility = if (item.isToday) View.VISIBLE else View.GONE
                itemView.setOnClickListener { onClick(item) }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
