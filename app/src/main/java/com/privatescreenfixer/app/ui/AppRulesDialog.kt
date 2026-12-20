package com.privatescreenfixer.app.ui

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.privatescreenfixer.app.model.AppRule
import com.privatescreenfixer.app.model.AppRuleMode
import com.privatescreenfixer.app.storage.ConfigRepository

/**
 * Dialog allowing the user to assign per-app behaviors:
 * - Hide the circle automatically (e.g. banking apps that request in-display fingerprint)
 * - Apply a specific color/opacity profile when that app is open.
 */
object AppRulesDialog {

    private data class InstalledAppItem(val packageName: String, val label: String)

    fun show(context: Context, onUpdated: () -> Unit) {
        val repo = ConfigRepository.getInstance(context)
        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

        val apps = pm.queryIntentActivities(launcherIntent, 0)
            .mapNotNull { ri ->
                val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == context.packageName) return@mapNotNull null
                val label = ri.loadLabel(pm)?.toString()?.trim().takeUnless { it.isNullOrEmpty() } ?: pkg
                InstalledAppItem(pkg, label)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = UiKit.dp(context, 16)
            setPadding(pad, UiKit.dp(context, 10), pad, pad)
        }

        val searchBox = EditText(context).apply {
            hint = "Pesquisar aplicativo (ex: Nubank, Itaú, YouTube)..."
            setTextColor(Color.WHITE)
            setHintTextColor(UiKit.COLOR_TEXT_MUTED)
        }
        container.addView(searchBox)
        container.addView(UiKit.spaceV(context, 8))

        val listContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                UiKit.dp(context, 380)
            )
            addView(listContainer)
        }
        container.addView(scroll)

        fun renderList(query: String) {
            listContainer.removeAllViews()
            val cfg = repo.getConfig()
            val rulesByPkg = cfg.appRules.associateBy { it.packageName }
            val q = query.trim().lowercase()

            val sorted = apps.filter {
                q.isEmpty() || it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
            }.sortedWith(
                compareByDescending<InstalledAppItem> { rulesByPkg.containsKey(it.packageName) }
                    .thenBy { it.label.lowercase() }
            )

            sorted.take(120).forEach { app ->
                val existing = rulesByPkg[app.packageName]
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    background = UiKit.roundedBg(
                        context,
                        if (existing != null) UiKit.COLOR_ELEVATED else Color.TRANSPARENT,
                        radiusDp = 10
                    )
                    val p = UiKit.dp(context, 10)
                    setPadding(p, p, p, p)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply {
                        bottomMargin = UiKit.dp(context, 4)
                    }
                }

                row.addView(TextView(context).apply {
                    text = app.label
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                })

                val statusDesc = when (existing?.mode) {
                    AppRuleMode.HIDE_OVERLAY -> "Ocultar bolinha automaticamente"
                    AppRuleMode.USE_PROFILE -> {
                        val pName = cfg.profiles.firstOrNull { it.id == existing.profileId }?.name ?: "Perfil"
                        "Usar perfil: $pName"
                    }
                    null -> "Padrão global"
                }

                row.addView(TextView(context).apply {
                    text = statusDesc
                    setTextColor(if (existing != null) UiKit.COLOR_ACCENT else UiKit.COLOR_TEXT_MUTED)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                })

                row.setOnClickListener {
                    chooseRuleForApp(context, app.packageName, app.label) {
                        renderList(searchBox.text.toString())
                        onUpdated()
                    }
                }
                listContainer.addView(row)
            }
        }

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                renderList(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        renderList("")

        AlertDialog.Builder(context)
            .setTitle("Regras por Aplicativo")
            .setView(container)
            .setPositiveButton("Concluir", null)
            .show()
    }

    private fun chooseRuleForApp(
        context: Context,
        packageName: String,
        appLabel: String,
        onChosen: () -> Unit
    ) {
        val repo = ConfigRepository.getInstance(context)
        val profiles = repo.getConfig().profiles

        val options = mutableListOf(
            "Usar configuração padrão (Sem regra)",
            "Ocultar bolinha neste app (ex: Banco / Digital)"
        )
        profiles.forEach { profile ->
            options.add("Aplicar perfil: ${profile.name}")
        }

        AlertDialog.Builder(context)
            .setTitle(appLabel)
            .setItems(options.toTypedArray()) { _, which ->
                when (which) {
                    0 -> repo.removeAppRule(packageName)
                    1 -> repo.upsertAppRule(
                        AppRule(
                            packageName = packageName,
                            appLabel = appLabel,
                            mode = AppRuleMode.HIDE_OVERLAY
                        )
                    )
                    else -> {
                        val profile = profiles.getOrNull(which - 2)
                        if (profile != null) {
                            repo.upsertAppRule(
                                AppRule(
                                    packageName = packageName,
                                    appLabel = appLabel,
                                    mode = AppRuleMode.USE_PROFILE,
                                    profileId = profile.id
                                )
                            )
                        }
                    }
                }
                onChosen()
            }
            .show()
    }
}
