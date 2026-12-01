package net.flowt.sekki24.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import net.flowt.sekki24.R
import net.flowt.sekki24.data.AppLogger
import net.flowt.sekki24.data.CalendarItemType
import net.flowt.sekki24.databinding.ActivityMainBinding
import net.flowt.sekki24.widget.WidgetScheduler

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var suppressNavListener = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.bottomNav) { v, insets ->
            val navBars = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            v.updatePadding(bottom = navBars.bottom)
            insets
        }

        WidgetScheduler.scheduleNextMidnightUpdate(this)

        binding.bottomNav.setOnItemSelectedListener { item ->
            if (suppressNavListener) return@setOnItemSelectedListener true
            when (item.itemId) {
                R.id.nav_detail -> {
                    val current = supportFragmentManager.findFragmentById(R.id.fragment_container)
                    if (current !is DetailFragment) {
                        showFragment(DetailFragment.newInstance(null, -1))
                    }
                    true
                }
                R.id.nav_calendar -> {
                    showFragment(CalendarFragment())
                    true
                }
                R.id.nav_settings -> {
                    showFragment(SettingsFragment())
                    true
                }
                else -> false
            }
        }

        if (savedInstanceState == null) {
            handleLaunchIntent(intent)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLaunchIntent(intent)
    }

    private fun handleLaunchIntent(intent: Intent?) {
        val type = CalendarItemType.fromKey(intent?.getStringExtra(EXTRA_ITEM_TYPE))
        val idx = intent?.getIntExtra(EXTRA_ITEM_INDEX, -1) ?: -1
        AppLogger.info(this, "MainActivity", "起動/遷移 type=$type idx=$idx")
        openDetail(type, idx)
    }

    fun openDetail(type: CalendarItemType?, index: Int) {
        if (binding.bottomNav.selectedItemId != R.id.nav_detail) {
            suppressNavListener = true
            binding.bottomNav.selectedItemId = R.id.nav_detail
            suppressNavListener = false
        }
        showFragment(DetailFragment.newInstance(type, index))
    }

    private fun showFragment(fragment: Fragment) {
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragment_container, fragment)
            .commit()
    }

    companion object {
        const val EXTRA_ITEM_TYPE = "extra_item_type"
        const val EXTRA_ITEM_INDEX = "extra_item_index"

        fun createOpenDetailIntent(
            context: Context,
            type: CalendarItemType,
            index: Int
        ): Intent {
            return Intent(context, MainActivity::class.java).apply {
                putExtra(EXTRA_ITEM_TYPE, type.key)
                putExtra(EXTRA_ITEM_INDEX, index)
            }
        }
    }
}
