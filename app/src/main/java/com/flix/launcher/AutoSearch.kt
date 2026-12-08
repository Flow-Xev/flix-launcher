package com.flix.launcher

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import java.text.Normalizer
import java.util.Locale

/**
 * Resilient, app-agnostic search automation for streaming apps that do not expose
 * a title deep link. It deliberately leaves ambiguous results on screen rather
 * than opening a potentially incorrect movie.
 */
object AutoSearch {
    private enum class Phase { FIND_SEARCH, TYPE_QUERY, SUBMIT, FIND_RESULT }

    class Job(val pkg: String, val query: String) {
        val expires = SystemClock.uptimeMillis() + 45_000L
        var phase = Phase.FIND_SEARCH
        var lastAct = 0L
        var phaseStarted = SystemClock.uptimeMillis()
        var openAttempts = 0
        var resultChecks = 0
        var queryWasSet = false
        var submitAttempts = 0
    }

    @Volatile private var job: Job? = null

    fun begin(pkg: String, query: String) {
        val clean = query.trim()
        if (pkg.isBlank() || clean.isBlank()) { job = null; return }
        job = Job(pkg, clean)
    }

    fun current(): Job? {
        val active = job ?: return null
        if (SystemClock.uptimeMillis() > active.expires) {
            job = null
            return null
        }
        return active
    }

    fun finish() { job = null }

    private fun normalize(value: CharSequence?): String {
        if (value.isNullOrBlank()) return ""
        return Normalizer.normalize(value.toString(), Normalizer.Form.NFKD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")
    }

    private fun nodes(root: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
        val result = ArrayList<AccessibilityNodeInfo>(128)
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        while (stack.isNotEmpty() && result.size < 1200) {
            val node = stack.removeLast()
            result.add(node)
            for (index in node.childCount - 1 downTo 0) {
                node.getChild(index)?.let(stack::addLast)
            }
        }
        return result
    }

    private fun description(node: AccessibilityNodeInfo): String =
        listOfNotNull(
            node.text, node.contentDescription, node.hintText,
            node.viewIdResourceName
        ).joinToString(" ").lowercase(Locale.ROOT)

    private fun clickableAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = node
        repeat(7) {
            val candidate = current ?: return null
            if (candidate.isVisibleToUser && candidate.isEnabled && candidate.isClickable) return candidate
            current = candidate.parent
        }
        return null
    }

    private fun click(node: AccessibilityNodeInfo): Boolean {
        val target = clickableAncestor(node) ?: node.takeIf { it.isClickable && it.isEnabled }
        return target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    private fun fieldScore(node: AccessibilityNodeInfo): Int {
        if (!node.isVisibleToUser || !node.isEnabled || !node.isEditable) return Int.MIN_VALUE
        if (node.isPassword) return Int.MIN_VALUE
        val hint = description(node)
        var score = 10
        if ("search" in hint || "query" in hint) score += 100
        if ("movie" in hint || "title" in hint || "find" in hint) score += 20
        if (node.isFocused) score += 15
        if (node.className?.toString()?.contains("EditText", true) == true) score += 5
        return score
    }

    private fun findSearchField(all: List<AccessibilityNodeInfo>) =
        all.filter { fieldScore(it) > Int.MIN_VALUE }.maxByOrNull(::fieldScore)

    private fun setText(node: AccessibilityNodeInfo, value: String): Boolean {
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }
        if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return true
        // Some TV search widgets expose paste but not SET_TEXT.
        return node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
    }

    private fun searchOpener(all: List<AccessibilityNodeInfo>): AccessibilityNodeInfo? {
        return all.asSequence()
            .filter { it.isVisibleToUser && it.isEnabled && !it.isEditable }
            .mapNotNull { node ->
                val label = description(node)
                val score = when {
                    Regex("\\b(search|find)\\b").containsMatchIn(label) -> 100
                    "ic_search" in label || "search_icon" in label -> 90
                    "magnif" in label -> 70
                    else -> 0
                }
                if (score == 0 || clickableAncestor(node) == null && !node.isClickable) null
                else node to score
            }
            .maxByOrNull { it.second }?.first
    }

    private fun submit(all: List<AccessibilityNodeInfo>, field: AccessibilityNodeInfo): Boolean {
        if (Build.VERSION.SDK_INT >= 30) {
            val enter = AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id
            if (field.performAction(enter)) return true
        }
        val button = all.asSequence()
            .filter { it.isVisibleToUser && it.isEnabled && !it.isEditable }
            .filter { Regex("\\b(search|go|submit)\\b").containsMatchIn(description(it)) }
            .mapNotNull { node -> clickableAncestor(node) ?: node.takeIf { it.isClickable } }
            .firstOrNull()
        return button?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    private fun isTitleMatch(candidate: String, wanted: String): Boolean {
        if (candidate.isBlank()) return false
        return candidate == wanted ||
            candidate.startsWith("$wanted ") ||
            candidate.startsWith("$wanted (") ||
            candidate.startsWith("$wanted:")
    }

    /**
     * Advance the state machine. Called by HomeKeyService after window/content
     * changes and while a job is active.
     */
    fun step(service: AccessibilityService) {
        val active = current() ?: return
        val now = SystemClock.uptimeMillis()
        if (now - active.lastAct < 450L) return
        val root = service.rootInActiveWindow ?: return
        if (root.packageName?.toString() != active.pkg) return
        val all = nodes(root)

        when (active.phase) {
            Phase.FIND_SEARCH -> {
                val field = findSearchField(all)
                if (field != null) {
                    if (setText(field, active.query)) {
                        active.queryWasSet = true
                        active.phase = Phase.SUBMIT
                        active.phaseStarted = now
                    }
                    active.lastAct = now
                    return
                }
                val opener = searchOpener(all)
                if (opener != null && active.openAttempts < 12 && click(opener)) {
                    active.openAttempts++
                    active.lastAct = now
                    return
                }
                if (now - active.phaseStarted > 12_000L) finish()
            }

            Phase.TYPE_QUERY -> {
                active.phase = Phase.FIND_SEARCH
                active.phaseStarted = now
            }

            Phase.SUBMIT -> {
                val field = findSearchField(all)
                if (now - active.phaseStarted < 650L) return
                if (field != null && submit(all, field)) {
                    active.phase = Phase.FIND_RESULT
                    active.phaseStarted = now
                    active.resultChecks = 0
                    active.lastAct = now
                    return
                }
                // Search-as-you-type apps may already have populated results.
                active.phase = Phase.FIND_RESULT
                active.phaseStarted = now
                active.lastAct = now
            }

            Phase.FIND_RESULT -> {
                if (now - active.phaseStarted < 1_100L) return
                val wanted = normalize(active.query)
                val candidates = all.asSequence()
                    .filter { it.isVisibleToUser && !it.isEditable }
                    .mapNotNull { node ->
                        val text = normalize(node.text)
                        if (isTitleMatch(text, wanted) && clickableAncestor(node) != null) {
                            clickableAncestor(node)
                        } else null
                    }
                    .distinctBy { description(it) + "|" + it.className }
                    .toList()

                // Auto-open only an unambiguous exact title. Similar titles,
                // remakes, and alternate editions remain available for D-pad selection.
                if (candidates.size == 1 && click(candidates[0])) {
                    finish()
                    return
                }
                active.resultChecks++
                active.lastAct = now
                if (active.resultChecks >= 10 || now - active.phaseStarted > 12_000L) finish()
            }
        }
        active.lastAct = now
    }
}
