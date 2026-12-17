package ly.anoma.hex.keyboard

import android.content.ClipboardManager
import android.content.Intent
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.UnderlineSpan
import android.widget.Toast
import kotlinx.coroutines.*
import ly.anoma.hex.MainActivity
import ly.anoma.hex.Profiles
import ly.anoma.hex.R
import ly.anoma.hex.TypingProfile
import ly.anoma.hex.typing.ExtraWords
import ly.anoma.hex.typing.PrivateSwipeIndex
import ly.anoma.hex.typing.PersonalDictionary
import ly.anoma.hex.speech.SpeechOptions

/** Per-editor state. Nothing here is stored on disk or copied out of the editor automatically. */
internal class StudioActions(private val ime: HexKeyboard) {
    private val engine get() = ime.engine
    private val allowed get() = !engine.secure && !Profiles.shielded
    private val view get() = engine.surface as? KeyboardView
    private var previewJob: Job? = null
    private var voiceTarget: EditAnchor? = null
    private var lastSpeech: String? = null
    private var session = 0
    private val undo = ArrayDeque<Pair<EditAnchor, String>>()
    private var fields = emptyList<String>()

    fun reset() {
        clearCalculation()
        session++
        undo.clear()
        fields = emptyList()
        lastSpeech = null
        cancelVoiceEdit()
        cancelPreview()
    }
    fun cancelVoiceEdit() { voiceTarget = null; retake = null }
    fun insertedSpeech(result: String) { if (allowed) lastSpeech = result.takeIf { it.length in 1..EditAnchor.LIMIT } }
    val commandPending get() = voiceTarget != null
    fun cancelPreview() {
        previewJob?.cancel()
        previewJob = null
        if (clipboardPreview != null) {
            clipboardPreview = null
            clipboardAccess { clipboard?.removePrimaryClipChangedListener(clipboardChanged) }
        }
    }

    private fun notice(message: String) = Toast.makeText(ime, message, Toast.LENGTH_SHORT).show()
    fun openSettings() {
        ime.startActivity(Intent(ime, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(MainActivity.EXTRA_PAGE, "studio"))
    }

    fun profiles(menu: SpeechMenu) = with(menu) {
        panel("Profiles") {
            note("${Profiles.active} · ${Profiles.reason()}")
            option("Change for this field") { dismiss(); Profiles.cycle(ime) }
            option("Use ${Profiles.active} in this app") { dismiss(); Profiles.assign(ime) }
            option("Profile settings") { dismiss(); openSettings() }
        }
    }

    fun suggestion(text: String, correction: Boolean): Boolean {
        if (!allowed || text.isBlank()) return false
        val typed = engine.typedWord
        val language = ime.typingLanguage
        val menu = view?.studioMenu() ?: return false
        val profile = Profiles.active
        menu.panel(text) {
            menu.note(when {
                correction -> "Proposed correction for “$typed” based on the dictionary, spelling and nearby keys."
                typed.isEmpty() -> "Offered after a word or swipe. A tap inserts this choice."
                typed == text -> "The spelling you typed. Pick it to keep it unchanged."
                else -> "A possible spelling or completion. Only marked corrections apply on space."
            })
            if (typed.isNotBlank()) {
                menu.option("Keep “$typed”") {
                    if (allowed && engine.typedWord == typed) engine.pickSuggestion(typed)
                    menu.dismiss()
                }
                menu.option("Save “$typed” in $profile") {
                    if (allowed && profile == Profiles.active && !PersonalDictionary.put(ime, profile, typed, ""))
                        notice("This spelling cannot be saved.")
                    menu.dismiss()
                }
                if (typed != text && language != null) menu.option("Block this replacement") {
                    if (allowed && profile == Profiles.active)
                        ime.feedback.block(language, typed, text, TypingProfile.valueOf(profile))
                    menu.dismiss()
                }
            }
            if (PrivateSwipeIndex.word(text) != null && !ExtraWords.swipe.blocks(text)) menu.option("Never swipe this word") {
                if (allowed && Profiles.active == profile) {
                    val settings = ExtraWords.settings(ime, profile)
                    if (settings.blocked.size < PrivateSwipeIndex.LIMIT)
                        ExtraWords.save(ime, settings.copy(names = settings.names - text, blocked = settings.blocked + text), profile)
                    else notice("Remove an entry in Language tools first.")
                }
                menu.dismiss()
            }
        }
        return true
    }

    fun layers(menu: SpeechMenu) {
        if (!allowed) return
        engine.clearForDictation()
        menu.panel("Layers") { addView(LayerPad(ime, ime, menu::dismiss)) }
    }

    fun access(menu: SpeechMenu) {
        if (!allowed) return
        menu.panel("Accessible keys") {
            addView(AccessPad(ime, engine::type, engine::delete, menu::dismiss), -1, menu.height.coerceAtLeast(1))
        }
    }

    private fun current(suffix: String? = null): EditAnchor? {
        if (!allowed) return null
        val ic = ime.currentInputConnection ?: return null
        return EditAnchor.read(ic, minOf(engine.selectionStart, engine.selectionEnd), suffix)
    }

    private fun same(anchor: EditAnchor): Boolean =
        current(if (anchor.selected) null else anchor.original) == anchor

    private fun remember(anchor: EditAnchor, original: String) {
        if (undo.size == 6) undo.removeFirst()
        undo.addLast(anchor to original)
    }

    fun rememberDeletion(deleted: String) {
        if (deleted.length !in 1..4096) return
        current("")?.let { remember(it, deleted) }
    }

    private fun applyEdit(anchor: EditAnchor, result: String, record: Boolean = true): Boolean {
        if (result.length > EditAnchor.LIMIT || !same(anchor)) return false
        if (!engine.replaceReviewed(anchor, result)) return false
        if (record) remember(anchor.after(result), anchor.original)
        return true
    }

    private fun undoEdit() {
        val entry = undo.lastOrNull()
        if (entry == null || !applyEdit(entry.first, entry.second, record = false)) {
            notice("Text changed or undo is unavailable here.")
        } else undo.removeLast()
    }

    fun tools(menu: SpeechMenu) = with(menu) {
        if (!allowed) return
        cancelPreview()
        panel("Edit and transform") {
            if (engine.canUndoSwipe) option("Undo swipe") { dismiss(); engine.undoSwipe() }
            if (engine.canUndoAutocorrection) option("Undo autocorrection") { dismiss(); engine.undoAutocorrection() }
            if (undo.lastOrNull()?.let { same(it.first) } == true) option("Undo last edit") { dismiss(); undoEdit() }
            option("Edit by voice", "Speak a command") { startVoiceEdit(menu) }
            option("Paste with preview") { paste(menu) }
            if (LocalRewrite.ready(ime)) option("Offline rewrite") { rewrite(menu) }
            note("Select text in the app, then choose a tool. Review the result before you replace it.")
            TextTools.groups.forEach { (group, names) ->
                option(group) {
                    panel(group) {
                        names.forEach { name ->
                            option(name) {
                                val anchor = current()?.takeIf { it.selected }
                                if (anchor == null) notice("Select text in an editable field first.")
                                else transform(menu, anchor, name) { TextTools.apply(name, anchor.original) }
                            }
                        }
                    }
                }
            }
        }
    }

    private var calculation: Job? = null
    private var chip: StripNotice? = null

    fun clearCalculation() {
        calculation?.cancel()
        calculation = null
        chip?.let { if (view?.shownNotice === it) view?.notice(null) }
        chip = null
    }

    fun offerCalculation() {
        clearCalculation()
        val host = view ?: return
        if (!allowed || host.compact || engine.selectionStart < 3 || engine.selectionStart != engine.selectionEnd) return
        calculation = CoroutineScope(Dispatchers.Main).launch {
            delay(450)
            if (!allowed || !ime.feedback.calculatorHints || view !== host || !host.isShown || host.shownNotice != null) return@launch
            val ic = ime.currentInputConnection ?: return@launch
            val hint = withContext(Dispatchers.IO) {
                val line = ic.getTextBeforeCursor(257, 0)?.toString()?.substringAfterLast('\n') ?: return@withContext null
                TextToolNumbers.hint(line)
            } ?: return@launch
            if (!allowed || view !== host || !host.isShown || host.shownNotice != null) return@launch
            chip = StripNotice("$hint · Review", "Dismiss calculation", tap = {
                if (allowed) host.studioMenu()?.let { calculate(it) }
            }, dismiss = {})
            host.notice(chip)
        }
    }

    fun calculate(menu: SpeechMenu) {
        if (!allowed) return
        val here = current() ?: return notice("This editor cannot supply text.")
        val target = if (here.selected) here else {
            val line = ime.currentInputConnection?.getTextBeforeCursor(257, 0)?.toString()?.substringAfterLast('\n')
            if (line.isNullOrBlank() || line.length > 256) null else current(line)
        } ?: return notice("Select a calculation or type it on a separate line.")
        val input = target.original.trim()
        if (input.length > 512) return notice("Select a shorter expression.")
        val regions = TextToolNumbers.regions(input)
        if (regions.isEmpty()) return transform(menu, target, "Calculate") { TextToolNumbers.result(input) }
        menu.panel(if ("India" in regions) "Which time zone?" else "Which measures?") {
            for ((label, expression) in regions) {
                menu.option(label) {
                    val output = TextToolNumbers.result(expression)
                    if (output != null) preview(menu, label, target, output)
                    else if ("India" in regions) notice("Include the date before the time: YYYY-MM-DD HH:MM UTC in IST.")
                    else notice("Choose units of the same kind.")
                }
            }
        }
    }

    private fun transform(menu: SpeechMenu, anchor: EditAnchor, name: String, clipboardAt: Long? = null,
                          compute: suspend () -> String?) {
        if (clipboardAt == null) cancelPreview() else previewJob?.cancel()
        menu.panel(name) { menu.note("Working on this device…"); menu.option("Cancel") { menu.dismiss() } }
        previewJob = CoroutineScope(Dispatchers.Main).launch {
            val result = try {
                withContext(Dispatchers.Default) { compute() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) { null }
            if (!isActive || !allowed || !menu.isShown) return@launch
            if (clipboardAt != null && !checkClipboardPreview(menu, clipboardAt)) return@launch
            if (result == null || result.length > EditAnchor.LIMIT) menu.panel(name) {
                menu.note("Cannot apply this tool to the selected text. Try a shorter or different selection.")
                menu.option("Back") { tools(menu) }
            } else preview(menu, name, anchor, result, clipboardAt = clipboardAt)
        }
    }

    private fun rewrite(menu: SpeechMenu) = with(menu) {
        val anchor = current()?.takeIf { it.selected } ?: return notice("Select text to rewrite.")
        panel("Offline rewrite") {
            listOf("Make shorter", "Fix grammar", "Make formal", "Simplify", "Summarize", "Translate to English", "Translate to French", "Translate to Spanish").forEach { instruction ->
                option(instruction) {
                    transform(menu, anchor, instruction) { LocalRewrite.run(ime, instruction, anchor.original) }
                }
            }
        }
    }

    private val clipboard by lazy { ime.getSystemService(ClipboardManager::class.java) }
    private var clipboardPreview: Pair<SpeechMenu, Long>? = null
    private val clipboardChanged = ClipboardManager.OnPrimaryClipChangedListener {
        clipboardPreview?.let { (menu, at) -> checkClipboardPreview(menu, at) }
    }

    private fun systemPaste(menu: SpeechMenu, message: String) {
        cancelPreview()
        menu.panel(ime.getString(R.string.keyboard_tool_paste)) {
            menu.note(message)
            menu.option(ime.getString(R.string.keyboard_tool_paste)) {
                menu.dismiss()
                if (!ime.pasteClipboard()) notice("Try the app’s Paste command.")
            }
        }
    }

    private fun checkClipboardPreview(menu: SpeechMenu, at: Long): Boolean {
        if (clipboardPreview != (menu to at)) return false
        if (ime.clipboardPreviewAllowed && clipboard?.readableDescription()
                ?.let { it.timestamp == at && it.canPreviewText() } == true) return true
        if (menu.isShown) systemPaste(menu, "Clipboard preview is no longer available.")
        else cancelPreview()
        return false
    }

    private fun paste(menu: SpeechMenu) = with(menu) {
        if (!ime.clipboardPreviewAllowed) return systemPaste(menu, "Clipboard preview is unavailable here.")
        val manager = clipboard ?: return systemPaste(menu, "Clipboard preview is unavailable.")
        val description = manager.readableDescription() ?: return systemPaste(menu, "Clipboard preview is unavailable.")
        if (!description.canPreviewText()) return systemPaste(menu, "This clip cannot be previewed.")
        val anchor = current() ?: return systemPaste(menu, "This editor does not support preview.")
        // Watch before reading; check the description again after the read to discard a replaced clip.
        if (clipboardAccess { manager.addPrimaryClipChangedListener(clipboardChanged) } == null)
            return systemPaste(menu, "Clipboard preview is unavailable.")
        val at = description.timestamp
        clipboardPreview = menu to at
        val clip = manager.matchingTextClip(description)
            ?: return systemPaste(menu, "Clipboard preview is unavailable.")
        val text = clip.getItemAt(0).text?.takeIf { it.length in 1..EditAnchor.LIMIT }?.toString()
            ?: return systemPaste(menu, "Preview needs a text clip under 8,193 characters.")
        if (!checkClipboardPreview(menu, at)) return
        panel("Paste") {
            option("Plain text") {
                if (checkClipboardPreview(menu, at)) preview(menu, "Paste", anchor, text, clipboardAt = at)
            }
            listOf("Dedent", "Block quote").forEach { tool ->
                option(tool) {
                    if (checkClipboardPreview(menu, at)) transform(menu, anchor, tool, clipboardAt = at) { TextTools.apply(tool, text) }
                }
            }
            option("Remove link trackers") {
                if (!checkClipboardPreview(menu, at)) return@option
                val link = TextToolLinks.withoutTrackers(text)
                if (link == null) notice("Copy one complete web link.")
                else preview(menu, "Clean link", anchor, link, clipboardLink = text, clipboardAt = at)
            }
            note("Clipboard\n$text")
        }
    }

    private fun marked(label: String, parts: List<RewriteReview.Part>): CharSequence {
        val result = SpannableStringBuilder(label)
        for (part in parts) {
            val start = result.length
            result.append(part.text)
            if (part.changed) result.setSpan(UnderlineSpan(), start, result.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return result
    }

    private fun preview(menu: SpeechMenu, title: String, anchor: EditAnchor, text: String,
                        ranges: List<IntRange> = emptyList(), shelf: Boolean = false, clipboardLink: String? = null,
                        clipboardAt: Long? = null) = with(menu) {
        panel(title) {
            val original = anchor.original
            val link = clipboardLink ?: original.takeIf { title == "Remove link trackers" }
            if (link != null) {
                val removed = TextToolLinks.removedParameters(link)
                if (removed.isEmpty()) note("No parameters removed. Signed links stay intact.")
                else note(marked("Removed parameters\n", removed.map { RewriteReview.Part(it + "\n", true) }))
                if (clipboardLink != null) note("Clipboard original\n$clipboardLink")
            }
            val diff = if (original.isNotEmpty() && text.isNotEmpty() && original.length + text.length <= 2400)
                RewriteReview.diff(original, text) else null
            if (diff != null) {
                val warnings = RewriteReview.warnings(original, text)
                if (warnings.isNotEmpty()) note("Check changes: " + warnings.joinToString())
                note(marked("Proposed\n", diff.second))
                note(marked("Original\n", diff.first))
            } else {
                note(if (text.isEmpty()) "Remove the selected text?" else text)
                if (original.isNotEmpty()) note("Original\n$original")
            }
            option(if (anchor.original.isEmpty()) "Insert" else "Replace", "✓") {
                if (clipboardAt != null && !checkClipboardPreview(menu, clipboardAt)) return@option
                if (shelf && text !in Shelf.items(ime)) { dismiss(); return@option notice("Shelf item expired.") }
                if (applyEdit(anchor, text)) {
                    if (ranges.isNotEmpty()) selectFirst(anchor.start, text, ranges)
                } else notice("The editor changed. Nothing was replaced.")
                dismiss()
            }
            option("Cancel", "×") { dismiss() }
        }
    }

    fun templates(menu: SpeechMenu): Unit = with(menu) {
        if (!allowed) return
        panel("Templates and shelf") {
            if (fields.isNotEmpty()) option("Next template field") { dismiss(); if (!nextField()) notice("Template field no longer available.") }
            option("Save selection to shelf") {
                val selection = current()?.original.orEmpty()
                if (selection.isNotBlank() && Shelf.add(ime, selection)) templates(menu)
                else notice("Select a short piece of text first.")
            }
            Shelf.items(ime).forEach { text ->
                option(text.lineSequence().first().take(40), "Shelf") {
                    if (text in Shelf.items(ime)) current()?.let { preview(menu, "Shelf", it, text, shelf = true) }
                }
            }
            Recipes.items(ime).forEach { name ->
                option(name, "Template") {
                    val anchor = current() ?: return@option notice("This editor cannot apply a template.")
                    val result = Recipes.renderResult(ime, name, anchor.original)
                    if (result == null) notice("Select text that works with this tool.")
                    else preview(menu, name, anchor, result.text, result.fields)
                }
            }
            option("Manage templates") { dismiss(); openSettings() }
        }
    }

    fun expandTrigger(before: String): Boolean {
        if (!allowed) return false
        val word = before.takeLastWhile { !it.isWhitespace() }
        if (RecipeRules.trigger(word) == null) return false
        val result = Recipes.expandResult(ime, word) ?: return false
        val anchor = current(word) ?: return false
        if (anchor.left.lastOrNull()?.isWhitespace() == false) return false
        if (!applyEdit(anchor, result.text + " ")) return false
        selectFirst(anchor.start, result.text, result.fields)
        return true
    }

    private fun selectFirst(start: Int, text: String, ranges: List<IntRange>) {
        fields = ranges.drop(1).map { text.substring(it) }
        val first = ranges.firstOrNull() ?: return
        ime.currentInputConnection?.setSelection(start + first.first, start + first.last + 1)
    }

    fun nextField(): Boolean {
        if (!allowed) return false
        val placeholder = fields.firstOrNull() ?: return false
        val ic = ime.currentInputConnection ?: return false
        val after = ic.getTextAfterCursor(EditAnchor.LIMIT, 0)?.toString() ?: return false
        val at = after.indexOf(placeholder)
        val end = maxOf(engine.selectionStart, engine.selectionEnd)
        if (at < 0 || end < 0 || !ic.setSelection(end + at, end + at + placeholder.length)) {
            fields = emptyList()
            return false
        }
        fields = fields.drop(1)
        return true
    }

    private data class Retake(val draft: String, val range: IntRange)
    private var retake: Retake? = null

    private fun review(menu: SpeechMenu, target: EditAnchor, draft: String) {
        val ranges = ReviewWords.ranges(draft)
        val marked = SpannableStringBuilder(draft)
        for (range in ranges) marked.setSpan(UnderlineSpan(), range.first, range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        menu.panel("Review dictation") {
            menu.note(marked)
            menu.option("Insert draft", "✓") {
                val result = insertion(draft, target.left.lastOrNull(), target.right.firstOrNull())
                if (applyEdit(target, result)) lastSpeech = result
                else notice("Text changed. Dictation was not inserted.")
                menu.dismiss()
            }
            menu.option("Discard", "×") { menu.dismiss() }
            if (ranges.isNotEmpty()) menu.note("Check names and numbers. Choose a word below to change it.")
            for (range in ranges) {
                val word = draft.substring(range)
                menu.option(word) {
                    menu.panel("Review · $word") {
                        menu.option("Speak this part again") retry@{
                            if (!same(target)) { menu.dismiss(); return@retry notice("The editor changed.") }
                            menu.dismiss()
                            retake = Retake(draft, range)
                            voiceTarget = target
                            if (!ime.studioDictate()) cancelVoiceEdit()
                        }
                        for (variant in listOf(word.lowercase(), word.uppercase()).distinct() - word) {
                            menu.option(variant) { review(menu, target, draft.replaceRange(range, variant)) }
                        }
                        menu.option("Remove") { review(menu, target, draft.removeRange(range)) }
                        menu.option("Back") { review(menu, target, draft) }
                    }
                }
            }
        }
    }

    private fun startVoiceEdit(menu: SpeechMenu) {
        val target = current()?.takeIf { it.selected } ?: lastSpeech?.let { current(it) }
            ?: return notice("Select text or dictate a phrase first.")
        menu.dismiss()
        voiceTarget = target
        if (!ime.studioDictate()) {
            cancelVoiceEdit()
            notice("Choose Dictate in Kern to allow microphone access.")
        }
    }

    /** Return true to consume the result. Commands never fall through to normal insertion. */
    fun spoken(text: String, options: SpeechOptions): Boolean {
        if (!allowed) return true
        val command = voiceTarget
        val retry = retake
        cancelVoiceEdit()
        if (command == null && !VoiceEdits.review(ime, options)) return false
        val target = command ?: current() ?: return true
        val token = session
        view?.post {
            if (token != session || !allowed || !same(target)) return@post
            val menu = view?.studioMenu() ?: return@post
            if (command == null) {
                review(menu, target, VoiceEdits.format(ime, text, options))
            } else if (retry != null) {
                review(menu, target, ReviewWords.replace(retry.draft, retry.range, text))
            } else if (VoiceEdits.isUndo(text)) {
                menu.panel("Undo") { menu.option("Undo last edit") { menu.dismiss(); undoEdit() } }
            } else {
                val alternatives = VoiceEdits.choices(text, target.original)
                when (alternatives.size) {
                    0 -> menu.panel("Edit by voice") { menu.note("Command unclear. Try “replace Tuesday with Thursday” or “make a list”.") }
                    1 -> preview(menu, "Voice edit", target, alternatives.first())
                    else -> menu.panel("Choose a match") {
                        alternatives.forEachIndexed { i, result ->
                            menu.option("${i + 1}. ${result.take(150)}") { preview(menu, "Voice edit", target, result) }
                        }
                    }
                }
            }
        }
        return true
    }
}
