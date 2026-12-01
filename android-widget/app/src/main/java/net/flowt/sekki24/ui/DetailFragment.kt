package net.flowt.sekki24.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import kotlinx.coroutines.launch
import net.flowt.sekki24.R
import net.flowt.sekki24.data.AppLogger
import net.flowt.sekki24.data.CalendarItemType
import net.flowt.sekki24.data.CalendarRepository
import net.flowt.sekki24.data.ImageCache
import net.flowt.sekki24.data.Season
import net.flowt.sekki24.data.SeasonalWord
import net.flowt.sekki24.databinding.FragmentDetailBinding

class DetailFragment : Fragment() {

    private var _binding: FragmentDetailBinding? = null
    private val binding get() = _binding!!

    private var currentType: CalendarItemType = CalendarItemType.KOU
    private var currentIndex: Int = -1
    private var currentImageUrl: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val argType = CalendarItemType.fromKey(arguments?.getString(ARG_TYPE))
        val argIdx = arguments?.getInt(ARG_INDEX, -1) ?: -1
        if (argType != null && argIdx >= 0) {
            currentType = argType
            currentIndex = argIdx
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentDetailBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.btnRetryPhoto.setOnClickListener {
            if (currentImageUrl.isNotBlank()) {
                loadHeroImage(currentImageUrl)
            }
        }

        binding.btnBackToday.setOnClickListener {
            showToday()
        }

        if (currentIndex < 0) {
            showToday()
        } else {
            renderItem(currentType, currentIndex)
        }
    }

    private fun showToday() {
        val ctx = requireContext()
        val repo = runCatching { CalendarRepository.getInstance(ctx) }.getOrElse { e ->
            AppLogger.error(ctx, "DetailFragment", "暦データ読込失敗", e)
            binding.detailTitle.text = "データ読込エラー"
            binding.detailBody.text = e.message ?: "暦データを読み込めませんでした。"
            return
        }
        val today = repo.getTodayCalendar()
        if (today.isSekkiFirstDay) {
            renderItem(CalendarItemType.SEKKI, today.sekki.index)
        } else {
            renderItem(CalendarItemType.KOU, today.kou.index)
        }
    }

    private fun renderItem(type: CalendarItemType, index: Int) {
        val ctx = requireContext()
        val repo = runCatching { CalendarRepository.getInstance(ctx) }.getOrElse { e ->
            AppLogger.error(ctx, "DetailFragment", "暦データ読込失敗", e)
            binding.detailTitle.text = "データ読込エラー"
            binding.detailBody.text = e.message ?: "暦データを読み込めませんでした。"
            return
        }
        val today = repo.getTodayCalendar()

        currentType = type
        currentIndex = index
        binding.detailScroll.scrollTo(0, 0)

        val words: List<SeasonalWord>
        val isTodayItem: Boolean

        if (type == CalendarItemType.SEKKI) {
            val sekki = repo.sekkiList[index]
            isTodayItem = (today.sekki.index == index)
            currentImageUrl = sekki.imageUrl

            binding.detailTypeBadge.text = "二十四節気 ・ ${sekki.season.label}"
            binding.detailTypeBadge.setBackgroundResource(seasonBadgeDrawable(sekki.season))
            binding.detailTitle.text = sekki.name
            binding.detailReading.text = sekki.reading
            binding.detailPeriod.text = "${sekki.periodText}頃"
            binding.detailBody.text = formatDescription(sekki.description)

            // 含まれる3つの候チップ
            binding.relatedLabel.text = "この節気に含まれる七十二候"
            binding.relatedChipGroup.removeAllViews()
            repo.getKousForSekki(sekki).forEach { kou ->
                val chip = Chip(ctx).apply {
                    text = "${kou.phaseLabel}：${kou.wamei}"
                    isCheckable = false
                    setOnClickListener {
                        renderItem(CalendarItemType.KOU, kou.index)
                    }
                }
                binding.relatedChipGroup.addView(chip)
            }

            words = repo.getSeasonalWordsForSekki(sekki)

            val prevIdx = repo.getPrevSekkiIndex(index)
            val nextIdx = repo.getNextSekkiIndex(index)
            binding.btnPrevItem.text = "← ${repo.sekkiList[prevIdx].name}"
            binding.btnNextItem.text = "${repo.sekkiList[nextIdx].name} →"
            binding.btnPrevItem.setOnClickListener { renderItem(CalendarItemType.SEKKI, prevIdx) }
            binding.btnNextItem.setOnClickListener { renderItem(CalendarItemType.SEKKI, nextIdx) }
        } else {
            val kou = repo.kouList[index]
            val parentSekki = repo.getSekkiForKou(kou)
            isTodayItem = (today.kou.index == index)
            currentImageUrl = kou.imageUrl

            binding.detailTypeBadge.text = "${kou.kouName} ・ ${parentSekki.name} ${kou.phaseLabel}"
            binding.detailTypeBadge.setBackgroundResource(seasonBadgeDrawable(kou.season))
            binding.detailTitle.text = kou.wamei
            binding.detailReading.text = kou.reading
            binding.detailPeriod.text = "${kou.periodText}頃"
            binding.detailBody.text = formatDescription(kou.description)

            // 属する二十四節気チップ
            binding.relatedLabel.text = "属する二十四節気"
            binding.relatedChipGroup.removeAllViews()
            val sekkiChip = Chip(ctx).apply {
                text = "${parentSekki.name}（${parentSekki.reading}） ${parentSekki.periodText}"
                isCheckable = false
                setOnClickListener {
                    renderItem(CalendarItemType.SEKKI, parentSekki.index)
                }
            }
            binding.relatedChipGroup.addView(sekkiChip)

            words = repo.getSeasonalWordsForKou(kou)

            val prevIdx = repo.getPrevKouIndex(index)
            val nextIdx = repo.getNextKouIndex(index)
            binding.btnPrevItem.text = "← ${repo.kouList[prevIdx].wamei}"
            binding.btnNextItem.text = "${repo.kouList[nextIdx].wamei} →"
            binding.btnPrevItem.setOnClickListener { renderItem(CalendarItemType.KOU, prevIdx) }
            binding.btnNextItem.setOnClickListener { renderItem(CalendarItemType.KOU, nextIdx) }
        }

        binding.detailTodayChip.visibility = if (isTodayItem) View.VISIBLE else View.GONE
        binding.btnBackToday.visibility = if (isTodayItem) View.GONE else View.VISIBLE

        renderSeasonalWords(words)
        loadHeroImage(currentImageUrl)
    }

    private fun renderSeasonalWords(words: List<SeasonalWord>) {
        val container = binding.seasonalWordsContainer
        container.removeAllViews()
        if (words.isEmpty()) {
            binding.seasonalWordsSection.visibility = View.GONE
            return
        }
        binding.seasonalWordsSection.visibility = View.VISIBLE
        val inflater = LayoutInflater.from(requireContext())
        words.forEach { word ->
            val card = inflater.inflate(R.layout.item_seasonal_word, container, false)
            card.findViewById<TextView>(R.id.word_term).text = word.term
            val readingView = card.findViewById<TextView>(R.id.word_reading)
            if (word.hasDistinctReading) {
                readingView.text = word.reading
                readingView.visibility = View.VISIBLE
            } else {
                readingView.visibility = View.GONE
            }
            card.findViewById<TextView>(R.id.word_explanation).text = formatDescription(word.explanation)
            container.addView(card)
        }
    }

    private fun loadHeroImage(url: String) {
        val ctx = requireContext()
        binding.heroImage.setImageDrawable(null)
        if (url.isBlank()) {
            binding.heroPhotoStatusBox.visibility = View.VISIBLE
            binding.heroPhotoStatusText.text = "写真URLが設定されていません"
            binding.btnRetryPhoto.visibility = View.GONE
            return
        }

        val cached = ImageCache.getCachedBitmapSync(ctx, url, 1080, 720)
        if (cached != null) {
            binding.heroImage.setImageBitmap(cached)
            binding.heroPhotoStatusBox.visibility = View.GONE
            return
        }

        binding.heroPhotoStatusBox.visibility = View.VISIBLE
        binding.heroPhotoStatusText.text = "写真を読み込み中..."
        binding.btnRetryPhoto.visibility = View.GONE

        viewLifecycleOwner.lifecycleScope.launch {
            val result = ImageCache.loadBitmap(ctx, url, 1080, 720)
            if (_binding == null || currentImageUrl != url) return@launch
            result.onSuccess { bmp ->
                binding.heroImage.setImageBitmap(bmp)
                binding.heroPhotoStatusBox.visibility = View.GONE
            }.onFailure { err ->
                binding.heroPhotoStatusBox.visibility = View.VISIBLE
                binding.heroPhotoStatusText.text = "写真取得失敗: ${err.message ?: "オフライン"}"
                binding.btnRetryPhoto.visibility = View.VISIBLE
            }
        }
    }

    private fun formatDescription(raw: String): String {
        return raw
            .replace("\r\n", "\n")
            .replace("。\n\n", "。\n\n")
            .replace("。", "。\n")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    private fun seasonBadgeDrawable(season: Season): Int = when (season) {
        Season.SPRING -> R.drawable.bg_badge_spring
        Season.SUMMER -> R.drawable.bg_badge_summer
        Season.AUTUMN -> R.drawable.bg_badge_autumn
        Season.WINTER -> R.drawable.bg_badge_winter
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val ARG_TYPE = "arg_type"
        private const val ARG_INDEX = "arg_index"

        fun newInstance(type: CalendarItemType?, index: Int): DetailFragment {
            return DetailFragment().apply {
                arguments = Bundle().apply {
                    if (type != null) putString(ARG_TYPE, type.key)
                    putInt(ARG_INDEX, index)
                }
            }
        }
    }
}
