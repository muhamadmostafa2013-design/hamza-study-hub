package com.hamza.studyhub.family

import android.app.DatePickerDialog
import android.os.Bundle
import android.net.Uri
import android.text.InputType
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.hamza.studyhub.ui.HamzaUi
import java.time.LocalDate

/** Parent-operated manual workspace. School connectors remain separate until account scoping is implemented. */
class FamilyActivity : AppCompatActivity() {
    private val store by lazy { FamilyStore(this) }
    private var selected: String? = null
    private var backupBusy = false
    private var openOnly = true
    private var filterKind: Kind? = null
    private var visibleLimit = 50
    private val exportFile = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) passwordDialog(true) { password -> backup(uri,password,true) }
    }
    private val importFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) passwordDialog(false) { password -> backup(uri,password,false) }
    }
    private var batchDestination: Pair<String,String>? = null
    private val batchFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val destination = batchDestination
        batchDestination = null
        if (uri != null && destination != null) reviewBatch(uri, destination.first, destination.second)
    }
    private fun reviewBatch(uri: Uri, child: String, source: String) {
        if (backupBusy) return
        backupBusy = true
        lifecycleScope.launch {
            try {
                val review = withContext(Dispatchers.IO) {
                    val raw = checkNotNull(contentResolver.openInputStream(uri)).use { FamilyBackup.readBounded(it,SchoolBatchEngine.MAX_BYTES) }
                    val batch = SchoolBatchEngine.parse(FamilyBackup.decodeUtf8(raw))
                    SchoolBatchEngine.preview(store.read(),child,source,batch)
                }
                val owner = review.before.children.single { it.id == child }
                val label = review.before.sources.single { it.id == source }.label
                val details = review.batch.rows.joinToString("\n\n") { row ->
                    val reference = "sfh1:${review.batch.provider.name}:${row.ref}"
                    val previous = review.before.tasks.firstOrNull { it.sourceId == source && it.externalRef == reference }
                    val current = "${row.title} · ${kind(row.kind)} · ${row.due ?: tr("بلا موعد", "Ohne Datum")}"
                    if (previous != null && (previous.title != row.title || previous.kind != row.kind || previous.due != row.due))
                        tr("السابق: ", "Bisher: ") + "${previous.title} · ${kind(previous.kind)} · ${previous.due ?: tr("بلا موعد", "Ohne Datum")}\n" + tr("الجديد: ", "Neu: ") + current + if(previous.done) tr(" (سيعاد فتحه)", " (wird wieder geöffnet)") else ""
                    else current
                }
                confirm("${owner.name} · $label · ${review.batch.provider.name}\n" +
                    tr("ملف غير موثق؛ راجع كل بند. جديد ${review.added}، معدل ${review.changed}، مطابق ${review.unchanged}.", "Nicht verifizierte Datei; alle Einträge prüfen. Neu ${review.added}, geändert ${review.changed}, gleich ${review.unchanged}.") + "\n\n" + details) {
                    if (!backupBusy) {
                        backupBusy = true
                        lifecycleScope.launch {
                            try {
                                withContext(Dispatchers.IO) { store.change { SchoolBatchEngine.apply(it, review) } }
                                render()
                            } catch(e: CancellationException) { throw e } catch(e: Exception) {
                                Toast.makeText(this@FamilyActivity,tr("تغيرت البيانات أو تعذر الحفظ؛ أعد المراجعة.", "Daten geändert oder Speichern fehlgeschlagen; erneut prüfen."),Toast.LENGTH_LONG).show()
                            } finally { backupBusy = false }
                        }
                    }
                }
            } catch(e: CancellationException) { throw e } catch(e: Exception) {
                Toast.makeText(this@FamilyActivity,tr("تعذر الاستيراد؛ تحقق من الملف والطفل والمصدر.", "Import fehlgeschlagen; Datei, Kind und Quelle prüfen."),Toast.LENGTH_LONG).show()
            } finally { backupBusy = false }
        }
    }
    // Selected local text only; never read other apps' inboxes or guess the student.
    private var messageDestination: String? = null
    private val messageFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val child = messageDestination
        messageDestination = null
        if (uri != null && child != null && !backupBusy) {
            backupBusy = true
            lifecycleScope.launch {
                try {
                    val raw = withContext(Dispatchers.IO) {
                        checkNotNull(contentResolver.openInputStream(uri)).use {
                            FamilyBackup.decodeUtf8(FamilyBackup.readBounded(it, 256 * 1024)).removePrefix("\uFEFF")
                        }
                    }
                    reviewMessage(child, raw)
                } catch (e: CancellationException) { throw e } catch (e: Exception) { assistantError() }
                finally { backupBusy = false }
            }
        }
    }
    // Uses the existing host branch's bounded, local OCR. No photo or OCR text is uploaded.
    private var photoDestination: Pair<String,com.hamza.studyhub.ocr.OnDevicePhotoText.Language>? = null
    private val photoFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target=photoDestination; photoDestination=null
        if(uri != null && target != null && !backupBusy) {
            backupBusy=true
            com.hamza.studyhub.ocr.OnDevicePhotoText.recognize(this,uri,target.second) { text ->
                runOnUiThread {
                    backupBusy=false
                    if(!isFinishing && !isDestroyed) {
                        if(text.isNullOrBlank() || text.length>100_000) assistantError()
                        else {
                            val input=EditText(this).apply { setText(text); minLines=4; filters=arrayOf(android.text.InputFilter.LengthFilter(100_000)) }
                            AlertDialog.Builder(this).setTitle(a("راجع النص المستخرج من الصورة","Erkannten Bildtext prüfen","Review recognized image text"))
                                .setView(input).setNegativeButton(android.R.string.cancel,null)
                                .setPositiveButton(android.R.string.ok) { _,_ -> reviewMessage(target.first,input.text.toString()) }.show()
                        }
                    }
                }
            }
        }
    }
    private fun selectPhoto(child: String) {
        if(backupBusy || photoDestination!=null || messageDestination!=null || batchDestination!=null) return
        val choices=com.hamza.studyhub.ocr.OnDevicePhotoText.Language.values()
        AlertDialog.Builder(this).setTitle(a("لغة الصورة","Bildsprache","Image language"))
            .setItems(choices.map { getString(it.label) }.toTypedArray()) { _,i ->
                photoDestination=child to choices[i]; photoFile.launch(arrayOf("image/*"))
            }.show()
    }
    private val assistantLang get() = when(resources.configuration.locales[0].language) {
        "de" -> ParentAssistant.Lang.DE; "en" -> ParentAssistant.Lang.EN; else -> ParentAssistant.Lang.AR
    }
    private fun a(ar: String, de: String, en: String) = when(assistantLang) {
        ParentAssistant.Lang.AR -> ar; ParentAssistant.Lang.DE -> de; ParentAssistant.Lang.EN -> en
    }
    private fun assistantError() = Toast.makeText(this,a("تعذرت قراءة الرسالة أو تغيرت البيانات. أعد المحاولة.", "Nachricht nicht lesbar oder Daten geändert.", "Message unreadable or data changed. Try again."),Toast.LENGTH_LONG).show()
    private fun pasteMessage(child: String) {
        val input = EditText(this).apply { hint = a("الصق رسالة المدرسة المختارة", "Ausgewählte Schulnachricht einfügen", "Paste selected school message"); minLines = 4; filters = arrayOf(android.text.InputFilter.LengthFilter(100_000)) }
        AlertDialog.Builder(this).setView(input).setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(android.R.string.ok) { _,_ -> reviewMessage(child,input.text.toString()) }.show()
    }
    private fun reviewMessage(child: String, raw: String) {
        try {
            val snapshot = store.read()
            val owner = snapshot.children.single { it.id == child }
            val candidates = ParentAssistant.extract(raw)
            if (candidates.isEmpty()) { Toast.makeText(this,a("لا توجد اقتراحات واضحة؛ أضف المهمة يدويًا.", "Keine klaren Vorschläge; manuell hinzufügen.", "No clear suggestions; add manually."),Toast.LENGTH_LONG).show(); return }
            val labels = candidates.map { "${ParentAssistant.label(it.kind,assistantLang)} · ${it.due ?: a("بلا موعد مؤكد","Ohne bestätigtes Datum","No confirmed date")}\n${it.evidence}" }.toTypedArray()
            AlertDialog.Builder(this).setTitle(a("اختر اقتراحًا للمراجعة", "Vorschlag zur Prüfung auswählen", "Choose a suggestion to review"))
                .setItems(labels) { _, index ->
                    val candidate = candidates[index]
                    confirm("${owner.name}\n${labels[index]}\n" + a("اقتراح آلي غير موثق. تحقق من النص والموعد والطفل قبل الحفظ كإدخال يدوي.", "Unbestätigter Regelvorschlag. Text, Datum und Kind vor manuellem Speichern prüfen.", "Unverified rule-based suggestion. Verify text, date and child before saving manually.")) {
                        mutate { ParentAssistant.save(it,snapshot,child,candidate) }
                    }
                }.setNegativeButton(android.R.string.cancel,null).show()
        } catch(e: Exception) { assistantError() }
    }
    private fun operationalPaste(child: String) {
        val input = EditText(this).apply { minLines = 4; filters = arrayOf(android.text.InputFilter.LengthFilter(100_000)) }
        AlertDialog.Builder(this).setTitle(a("رسوم ورحلات وتغييرات ومستلزمات", "Gebühren, Ausflüge, Änderungen und Material", "Fees, trips, changes and supplies"))
            .setView(input).setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(android.R.string.ok) { _,_ ->
                try {
                    val owner=store.read().children.single { it.id==child }
                    val notices=SchoolDay.notices(input.text.toString())
                    if(notices.isEmpty()) { assistantError() } else {
                        val labels=notices.map { n -> (if(n.changed) a("تغيير محتمل — تحقق من المصدر", "Mögliche Änderung — Quelle prüfen", "Possible change — verify source") else a("مراجعة يدوية", "Manuell prüfen", "Manual review")) + "\n" + n.text }.toTypedArray()
                        AlertDialog.Builder(this).setTitle(owner.name).setItems(labels) { _,i ->
                            val notice=notices[i]
                            if(notice.changed) AlertDialog.Builder(this).setMessage(notice.text+"\n"+a("راجع المصدر وعدّل الموعد الأصلي يدويًا. لا تغيير تلقائي.","Quelle prüfen und Termin manuell ändern. Keine automatische Änderung.","Verify the source and edit the original entry manually. No automatic change.")).setPositiveButton(android.R.string.ok,null).show()
                            else addTask(child,draft=notice)
                        }.setNegativeButton(android.R.string.cancel,null).show()
                    }
                } catch(e: Exception) { assistantError() }
            }.show()
    }
    private fun todayCard(content:LinearLayout,state:FamilyState) {
        val o=SchoolDay.overview(state,LocalDate.now(),selected)
        val card=HamzaUi.card(this,radius=22,padding=16); val body=HamzaUi.cardContent(card)
        body.addView(HamzaUi.title(this,a("يوم الأسرة في دقيقتين","Familientag in zwei Minuten","Family day in two minutes"),21f))
        fun section(title:String,entries:List<SchoolDay.Entry>) {
            body.addView(HamzaUi.section(this,"$title · ${entries.size}"))
            entries.take(3).forEach { e -> body.addView(HamzaUi.subtitle(this,"${e.child.name} · ${e.task.title} · ${e.task.due ?: "?"}")) }
            if(entries.size>3) body.addView(HamzaUi.subtitle(this,a("بقية البنود في قائمة المهام","Weitere Einträge in der Aufgabenliste","More items in the task list")))
        }
        section(a("اليوم والمتأخر","Heute und überfällig","Today and overdue"),o.urgent)
        section(a("الأسبوع القادم","Nächste 7 Tage","Next 7 days"),o.upcoming)
        section(a("بلا موعد — راجعها","Ohne Datum — prüfen","Undated — review"),o.unknown)
        body.addView(HamzaUi.subtitle(this,a("المصادر اليدوية النشطة: ${o.active}؛ المتوقفة: ${o.disabled}. لا يوجد تحقق مباشر من المدرسة.","Manuell aktive Quellen: ${o.active}; deaktiviert: ${o.disabled}. Keine direkte Schulprüfung.","Active manual sources: ${o.active}; disabled: ${o.disabled}. No live school verification.")))
        content.addView(card,HamzaUi.marginTop(this,12))
    }
    private fun report(state: FamilyState) {
        val now = LocalDate.now()
        val report = ParentAssistant.daily(state,now).joinToString("\n\n") { d ->
            val plan = ParentAssistant.plan(state,d.child.id,now,30)
            val counts = a("متأخر ${d.overdue.size} | اليوم ${d.today.size} | ٧ أيام ${d.upcoming.size} | بلا موعد ${d.undated.size} | مكتمل إجمالًا ${d.completedTotal}", "Überfällig ${d.overdue.size} | Heute ${d.today.size} | 7 Tage ${d.upcoming.size} | Ohne Datum ${d.undated.size} | Insgesamt erledigt ${d.completedTotal}", "Overdue ${d.overdue.size} | Today ${d.today.size} | Next 7 days ${d.upcoming.size} | Undated ${d.undated.size} | Completed overall ${d.completedTotal}")
            val tasks = (d.overdue+d.today+d.upcoming).take(10).joinToString("\n") { "• ${it.title} — ${it.due}" }
            val exams = d.exams.take(5).joinToString("\n") { "• ${it.title} — ${it.due ?: "?"}" }
            "${d.child.name}\n$counts\n$tasks\n" + a("الامتحانات المفتوحة", "Offene Prüfungen", "Open exams") + " (${d.exams.size})\n$exams\n" + a("خطة مقترحة 30 دقيقة", "30-Minuten-Vorschlag", "Suggested 30-minute plan") + "\n" + plan.joinToString("\n") { "${it.minutes} min · ${it.task.title}" }
        }
        AlertDialog.Builder(this).setTitle(a("ملخص الأسرة اليوم والأسبوع القادم", "Familienübersicht heute und nächste 7 Tage", "Family overview today and next 7 days"))
            .setMessage(a("من السجل المحلي فقط؛ لا يقيس مستوى التعلم.\n\n", "Nur lokale Einträge; keine Aussage über Lernleistung.\n\n", "Local records only; not a measure of learning.\n\n") + report)
            .setPositiveButton(android.R.string.ok,null).show()
    }
    private val german get() = resources.configuration.locales[0].language == "de"
    private fun tr(ar: String, de: String) = if (german) de else ar
    private fun kind(k: Kind) = when(k) {
        Kind.HOMEWORK -> tr("واجب", "Hausaufgabe")
        Kind.EXAM -> tr("امتحان", "Prüfung")
        Kind.EVENT -> tr("موعد", "Termin")
        Kind.SUPPLY -> tr("مستلزمات", "Material")
    }
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); selected = savedInstanceState?.getString("child"); openOnly = savedInstanceState?.getBoolean("openOnly", true) ?: true; filterKind = savedInstanceState?.getString("filterKind")?.let(Kind::valueOf); render() }
    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); outState.putString("child", selected); outState.putBoolean("openOnly",openOnly); outState.putString("filterKind",filterKind?.name) }
    private fun render() {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutDirection = if(german) View.LAYOUT_DIRECTION_LTR else View.LAYOUT_DIRECTION_RTL; setBackgroundColor(HamzaUi.bg) }
        val scroll = ScrollView(this).apply { addView(content); isFillViewport = true }
        HamzaUi.insetScrollable(this, scroll, content, 20, 20, 24)
        setContentView(scroll)
        fun line(text: String) = content.addView(HamzaUi.subtitle(this, text), HamzaUi.marginTop(this, 8))
        fun button(text: String, action: () -> Unit) = content.addView(HamzaUi.secondaryButton(this, text).apply { setOnClickListener { action() } }, HamzaUi.marginTop(this, 8))
        content.addView(HamzaUi.title(this, "SmartEdu Family Hub"))
        line(tr("مساحة الأسرة المحلية • استيراد بمراجعة ولي الأمر. لا يوجد اتصال تلقائي بالمصادر هنا.", "Lokaler Familienbereich • manuell geprüfte Importe. Keine automatische Schulanbindung hier."))
        val state = try { store.read() } catch(e: Exception) { line(tr("تعذر قراءة البيانات. لم يتم حذفها أو استبدالها.", "Daten nicht lesbar. Sie wurden nicht gelöscht oder überschrieben.")); return }
        if (selected != null && state.children.none { it.id == selected }) selected = null
        todayCard(content,state)
        button(tr("إنشاء نسخة احتياطية مشفرة", "Verschlüsselte Sicherung erstellen")) {
            if (!backupBusy) exportFile.launch("SmartEdu-Family.sfhb")
        }
        button(tr("استعادة نسخة احتياطية", "Sicherung wiederherstellen")) {
            if (!backupBusy) importFile.launch(arrayOf("*/*"))
        }
        button(tr("إضافة ابن أو ابنة", "Kind hinzufügen")) { addChild() }
        button(tr("عرض جميع الأبناء", "Alle Kinder anzeigen")) { selected = null; visibleLimit = 50; render() }
        state.children.forEach { child -> button((if(selected == child.id) "✓ " else "") + child.name + " · " + child.grade) { selected = child.id; visibleLimit = 50; render() } }
        button(a("مساعد ولي الأمر • تقرير وخطة", "Elternassistent • Bericht und Plan", "Parent assistant • report and plan")) { report(state) }
        val summary = state.summary(LocalDate.now(), selected)
        content.addView(HamzaUi.title(this, tr("المتابعة", "Übersicht"), 21f), HamzaUi.marginTop(this, 18))
        line(tr("متبقي: ${summary.open} | متأخر: ${summary.overdue} | اليوم: ${summary.today} | مكتمل: ${summary.completed} | بلا موعد: ${summary.unknownDate}", "Offen: ${summary.open} | Überfällig: ${summary.overdue} | Heute: ${summary.today} | Erledigt: ${summary.completed} | Ohne Datum: ${summary.unknownDate}"))
        val child = state.children.firstOrNull { it.id == selected }
        if (child != null) {
            button(a("الدرجات والحضور والمصروفات", "Noten, Anwesenheit und Gebühren", "Grades, attendance and fees")) { recordCenter(child.id) }
            button(a("رسائل الرسوم والرحلات والتغييرات","Gebühren, Ausflüge und Änderungen","Fees, trips and changes")) { if (!backupBusy) operationalPaste(child.id) }
            button(a("تحليل رسالة مدرسية ملصقة", "Eingefügte Schulnachricht prüfen", "Review pasted school message")) { if (!backupBusy) pasteMessage(child.id) }
            button(a("استيراد صورة واستخراج النص","Bild importieren und Text erkennen","Import image and recognize text")) { selectPhoto(child.id) }
            button(a("استيراد ملف نصي من الهاتف", "Textdatei vom Gerät importieren", "Import text file from phone")) {
                if (!backupBusy && messageDestination == null && batchDestination == null) {
                    messageDestination = child.id
                    messageFile.launch(arrayOf("text/plain"))
                }
            }
            button(tr("تعديل الملف", "Profil bearbeiten")) { addChild(child) }
            button(tr("إضافة مهمة لـ ${child.name}", "Eintrag für ${child.name}")) { addTask(child.id) }
            button(tr("إضافة مصدر مدرسي", "Schulquelle hinzufügen")) { addSource(child.id) }
            state.sourcesFor(child.id).forEach { source ->
                line("${source.kind.name} · ${source.label} · " + if (source.active) tr("يدوي / غير موثق", "Manuell / nicht verifiziert") else tr("متوقف", "Deaktiviert"))
                if (source.active) {
                    button(tr("استيراد مهمة من ${source.label}", "Eintrag aus ${source.label} übernehmen")) { addTask(child.id, source) }
                    button(tr("استيراد ملف مهام SFH", "SFH-Aufgabendatei importieren")) {
                        if (!backupBusy && batchDestination == null) {
                            batchDestination = child.id to source.id
                            batchFile.launch(arrayOf("text/*", "application/octet-stream"))
                        }
                    }
                    button(tr("نسخ معرفات الربط", "Zuordnungs-IDs kopieren")) {
                        val clipboard = checkNotNull(getSystemService(android.content.ClipboardManager::class.java))
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("SFH binding", "${child.id}\n${source.id}"))
                        Toast.makeText(this,tr("تم نسخ معرف الطفل والمصدر", "Kind- und Quellen-ID kopiert"),Toast.LENGTH_SHORT).show()
                    }
                    button(tr("إيقاف المصدر", "Quelle deaktivieren")) { confirm(tr("إيقاف الاستيراد من هذا المصدر؟ تبقى المهام السابقة.", "Import deaktivieren? Bisherige Einträge bleiben erhalten.")) { mutate { it.disableSource(child.id, source.id) } } }
                } else {
                    button(tr("إعادة تفعيل المصدر", "Quelle reaktivieren")) { confirm(tr("إعادة السماح بالاستيراد اليدوي؟", "Manuellen Import erneut erlauben?")) { mutate { it.enableSource(source) } } }
                }
            }
            button(tr("حذف ملف ${child.name}", "Profil ${child.name} löschen")) { confirm(tr("حذف الملف ومهامه ومصادره من التطبيق؟ النسخ الاحتياطية القديمة لا تُحذف تلقائيًا.", "Profil und lokale Einträge löschen? Alte Sicherungen bleiben bestehen.")) { mutate { it.removeChild(child.id) } } }
        } else line(tr("اختر أحد الأبناء لإضافة مهمة.", "Kind auswählen, um einen Eintrag hinzuzufügen."))
        button(if(openOnly) tr("عرض المكتملة أيضًا", "Auch erledigte anzeigen") else tr("المفتوحة فقط", "Nur offene")) { openOnly = !openOnly; visibleLimit = 50; render() }
        button(tr("نوع المهمة: ", "Eintragstyp: ") + (filterKind?.let(::kind) ?: tr("الكل", "Alle"))) {
            val types = Kind.values()
            AlertDialog.Builder(this).setItems((listOf(tr("الكل", "Alle")) + types.map(::kind)).toTypedArray()) { _, i -> filterKind = if(i == 0) null else types[i-1]; visibleLimit = 50; render() }.show()
        }
        val visible = state.visible(selected).filter { (!openOnly || !it.done) && (filterKind == null || it.kind == filterKind) }
        line(tr("عرض ${minOf(visible.size,visibleLimit)} من ${visible.size}", "${minOf(visible.size,visibleLimit)} von ${visible.size} angezeigt"))
        visible.take(visibleLimit).forEach { task ->
            val owner = state.children.first { it.id == task.childId }
            val card = HamzaUi.card(this)
            val body = HamzaUi.cardContent(card)
            body.layoutDirection = content.layoutDirection
            body.addView(HamzaUi.title(this, task.title, 18f))
            body.addView(HamzaUi.subtitle(this, "${owner.name} · ${kind(task.kind)} · ${task.due ?: tr("بلا موعد", "Ohne Datum")} · ${if(task.done) tr("مكتمل", "Erledigt") else tr("مفتوح", "Offen")}"))
            task.sourceId?.let { sourceId ->
                val source = state.sources.first { it.id == sourceId }
                body.addView(HamzaUi.subtitle(this, "${source.kind.name} · ${source.label} · " + tr("استيراد يدوي غير موثق", "Manuell importiert, nicht verifiziert")))
            }
            body.addView(HamzaUi.secondaryButton(this, if(task.done) tr("إعادة فتح", "Wieder öffnen") else tr("تم الإنجاز", "Erledigt markieren")).apply { setOnClickListener { mutate { it.setReviewedDone(task, !task.done) } } })
            if(task.sourceId == null) body.addView(HamzaUi.secondaryButton(this,tr("تعديل", "Bearbeiten")).apply { setOnClickListener { addTask(task.childId, editing = task) } })
            body.addView(HamzaUi.secondaryButton(this, tr("حذف", "Löschen"), HamzaUi.danger).apply { setOnClickListener { confirm(tr("حذف المهمة؟", "Eintrag löschen?")) { mutate { it.removeReviewedTask(task) } } } })
            content.addView(card, HamzaUi.marginTop(this, 10))
        }
        if (visible.size > visibleLimit) button(tr("عرض المزيد", "Mehr anzeigen")) { visibleLimit += 50; render() }
    }
    private fun recordCenter(child: String) {
        try {
            val state=store.read(); val owner=state.children.single { it.id==child }; val o=SchoolRecords.overview(state,child)
            val body=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(20,20,20,20) }
            fun line(text: String) { body.addView(HamzaUi.subtitle(this,text)) }
            line(a("سجل يدوي، ليس تقريرًا رسميًا أو إيصال دفع", "Manuelle Einträge, kein offizielles Zeugnis oder Beleg", "Manual records, not official grades or payment receipts"))
            line(o.attendance.entries.joinToString(" · ") { "${recordStatus(it.key)}: ${it.value}" })
            line(a("مبالغ مستحقة مسجلة: ","Erfasste offene Gebühren: ","Recorded due fees: ")+money(o.duePiastres)+" EGP")
            line(a("مبالغ أبلغ ولي الأمر بسدادها: ","Als bezahlt gemeldet: ","Reported paid: ")+money(o.reportedPaidPiastres)+" EGP")
            o.practice.take(20).forEach { q -> line(q.subject+" · "+q.attempts+" · "+String.format(java.util.Locale.ROOT,"%.1f%%",q.percent)+if(q.reviewSuggested) a(" • مراجعة مقترحة"," • Wiederholung empfohlen"," • review suggested") else "") }
            val dialog=AlertDialog.Builder(this).setTitle(owner.name).setView(ScrollView(this).apply { addView(body) }).setNegativeButton(android.R.string.cancel,null).create()
            body.addView(HamzaUi.primaryButton(this,a("إضافة سجل","Eintrag hinzufügen","Add record")).apply { setOnClickListener { dialog.dismiss(); val kinds=RecordKind.values(); AlertDialog.Builder(this@FamilyActivity).setItems(kinds.map(::recordKind).toTypedArray()) { _,i -> recordForm(child,kinds[i],null) }.show() } })
            val rows=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }; body.addView(rows)
            val more=HamzaUi.secondaryButton(this,a("عرض المزيد","Mehr anzeigen","Show more")); body.addView(more)
            val records=state.records.filter { it.childId==child }.sortedByDescending { it.date }; var offset=0
            fun page() {
                records.drop(offset).take(30).forEach { r ->
                    val detail=when(r.kind) { RecordKind.FEE -> money(r.value.toLong())+" EGP · "+recordStatus(r.status); RecordKind.ATTENDANCE -> recordStatus(r.status); else -> "${r.value}/${r.maximum}" }
                    rows.addView(HamzaUi.secondaryButton(this,"${r.date} · ${recordKind(r.kind)} · ${r.title} · $detail").apply { setOnClickListener { dialog.dismiss(); recordForm(child,r.kind,r) } })
                }
                offset+=30; more.visibility=if(offset<records.size) View.VISIBLE else View.GONE
            }
            more.setOnClickListener { page() }; page(); dialog.show()
        } catch(e: Exception) { assistantError() }
    }
    private fun money(piastres: Long) = java.math.BigDecimal.valueOf(piastres,2).toPlainString()
    private fun recordKind(k: RecordKind) = when(k) {
        RecordKind.GRADE -> a("درجة مدرسية","Schulnote","School grade")
        RecordKind.PRACTICE -> a("نتيجة تدريب","Übungsergebnis","Practice result")
        RecordKind.ATTENDANCE -> a("الحضور","Anwesenheit","Attendance")
        RecordKind.FEE -> a("مصروفات","Gebühren","Fees")
    }
    private fun recordStatus(s: RecordStatus) = when(s) {
        RecordStatus.SCORED -> a("مسجل","Erfasst","Recorded")
        RecordStatus.PRESENT -> a("حاضر","Anwesend","Present")
        RecordStatus.ABSENT -> a("غائب","Abwesend","Absent")
        RecordStatus.LATE -> a("متأخر","Verspätet","Late")
        RecordStatus.EXCUSED -> a("بعذر","Entschuldigt","Excused")
        RecordStatus.DUE -> a("مستحق","Offen","Due")
        RecordStatus.PAID_REPORTED -> a("سداد مبلغ مُبلغ عنه","Als bezahlt gemeldet","Reported paid")
    }
    private fun recordForm(child: String,k: RecordKind,old: SchoolRecord?) {
        val body=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(20,12,20,12) }
        fun field(h: String,v: String)=EditText(this).apply { hint=h; setText(v); setSingleLine(); body.addView(this) }
        val title=field(a("المادة أو الوصف","Fach oder Beschreibung","Subject or description"),old?.title.orEmpty())
        val date=field("YYYY-MM-DD",(old?.date ?: LocalDate.now()).toString())
        val numeric=k==RecordKind.GRADE || k==RecordKind.PRACTICE
        val value=if(numeric || k==RecordKind.FEE) field(if(numeric) a("الدرجة","Punkte","Points") else "EGP",old?.let { if(numeric) it.value.toString() else money(it.value.toLong()) }.orEmpty()) else null
        val max=if(numeric) field(a("الدرجة الكلية","Maximalpunkte","Maximum points"),old?.maximum?.toString().orEmpty()) else null
        val statuses=when(k) { RecordKind.ATTENDANCE -> listOf(RecordStatus.PRESENT,RecordStatus.ABSENT,RecordStatus.LATE,RecordStatus.EXCUSED); RecordKind.FEE -> listOf(RecordStatus.DUE,RecordStatus.PAID_REPORTED); else -> listOf(RecordStatus.SCORED) }
        val status=android.widget.Spinner(this).apply { adapter=android.widget.ArrayAdapter(this@FamilyActivity,android.R.layout.simple_spinner_dropdown_item,statuses.map(::recordStatus)); setSelection(statuses.indexOfFirst { it==old?.status }.coerceAtLeast(0)); body.addView(this) }
        val builder=AlertDialog.Builder(this).setTitle(recordKind(k)).setView(ScrollView(this).apply { addView(body) }).setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,null)
        if(old!=null) builder.setNeutralButton(a("حذف","Löschen","Delete")) { _,_ -> confirm(a("حذف السجل؟","Eintrag löschen?","Delete record?")) { mutate { it.deleteRecord(old) } } }
        val dialog=builder.create(); dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            try {
                val n=when { numeric -> value!!.text.toString().trim().toInt(); k==RecordKind.FEE -> value!!.text.toString().trim().toBigDecimal().movePointRight(2).intValueExact(); else -> 0 }
                val r=SchoolRecord(old?.id ?: java.util.UUID.randomUUID().toString(),child,k,title.text.toString().trim(),LocalDate.parse(date.text.toString().trim()),n,max?.text?.toString()?.trim()?.toInt() ?: 0,statuses[status.selectedItemPosition])
                if(mutate { it.saveRecord(r,old) }) { dialog.dismiss(); recordCenter(child) }
            } catch(e: Exception) { assistantError() }
        }
    }
    private fun passwordDialog(exporting: Boolean, action: (CharArray) -> Unit) {
        if (backupBusy) return
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24,0,24,0) }
        fun field(hintText: String) = EditText(this).apply {
            hint = hintText
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSaveEnabled = false
        }
        val pass = field(tr("عبارة مرور (12 حرفًا على الأقل)", "Passphrase (mind. 12 Zeichen)"))
        box.addView(pass)
        val repeat = if(exporting) field(tr("أعد عبارة المرور", "Passphrase wiederholen")).also { box.addView(it) } else null
        val dialog = AlertDialog.Builder(this).setTitle(tr("نسخة احتياطية مشفرة", "Verschlüsselte Sicherung"))
            .setMessage(tr("لا تشمل حسابات المدرسة أو الصور. لا يمكن استعادة الملف بدون عبارة المرور.", "Ohne Schulzugänge oder Fotos. Ohne Passphrase nicht wiederherstellbar."))
            .setView(box).setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,null).create()
        dialog.setOnDismissListener { pass.text.clear(); repeat?.text?.clear() }
        dialog.setOnShowListener { dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val value = CharArray(pass.text.length) { pass.text[it] }
            val same = repeat == null || (repeat.text.length == value.size && value.indices.all { value[it] == repeat.text[it] })
            if (value.size !in 12..256 || !same) { value.fill('\u0000'); pass.error=tr("راجع عبارة المرور", "Passphrase prüfen"); return@setOnClickListener }
            dialog.dismiss(); action(value)
        } }; dialog.show()
    }
    private fun backup(uri: Uri, password: CharArray, exporting: Boolean) {
        backupBusy=true
        lifecycleScope.launch {
            try {
                if (exporting) {
                    withContext(Dispatchers.IO) {
                        val plain = FamilyCodec.encode(store.read()).toByteArray(Charsets.UTF_8)
                        val encrypted = try { FamilyBackup.encrypt(plain,password) } finally { plain.fill(0) }
                        checkNotNull(contentResolver.openOutputStream(uri,"wt")).use { it.write(encrypted); it.flush() }
                    }
                    Toast.makeText(this@FamilyActivity,tr("تم حفظ النسخة المشفرة", "Verschlüsselte Sicherung gespeichert"),Toast.LENGTH_LONG).show()
                } else {
                    val (expected,replacement) = withContext(Dispatchers.IO) {
                        val blob = checkNotNull(contentResolver.openInputStream(uri)).use { FamilyBackup.readBounded(it) }
                        val plain = FamilyBackup.decrypt(blob,password)
                        val restored = try { FamilyCodec.decode(FamilyBackup.decodeUtf8(plain)) } finally { plain.fill(0) }
                        store.read() to restored
                    }
                    confirm(tr("استبدال بيانات الأسرة المحلية بالكامل؟ النسخة: ${replacement.children.size} أبناء، ${replacement.tasks.size} مهام، ${replacement.sources.size} مصادر، ${replacement.records.size} سجلات مدرسية. احفظ نسخة من البيانات الحالية أولًا.", "Alle lokalen Familiendaten ersetzen? Sicherung: ${replacement.children.size} Kinder, ${replacement.tasks.size} Einträge, ${replacement.sources.size} Quellen, ${replacement.records.size} Schulaufzeichnungen. Vorher aktuelle Daten sichern.")) {
                        if (!backupBusy) {
                            backupBusy=true
                            lifecycleScope.launch {
                                try { withContext(Dispatchers.IO) { store.restore(expected,replacement) }; selected=null; render() }
                                catch(e: CancellationException) { throw e } catch(e: Exception) { backupError() }
                                finally { backupBusy=false }
                            }
                        }
                    }
                }
            } catch(e: CancellationException) { throw e } catch(e: Exception) { backupError() }
            finally { password.fill('\u0000'); backupBusy=false }
        }
    }
    private fun backupError() { Toast.makeText(this,tr("تعذر إكمال العملية. راجع الملف وعبارة المرور وحالة البيانات.", "Vorgang fehlgeschlagen. Datei, Passphrase und Daten prüfen."),Toast.LENGTH_LONG).show() }
    private fun mutate(transform: (FamilyState) -> FamilyState): Boolean = try { store.change(transform); render(); true } catch(e: Exception) { Toast.makeText(this, tr("تعذر الحفظ. راجع المدخلات.", "Speichern fehlgeschlagen. Eingaben prüfen."), Toast.LENGTH_LONG).show(); false }
    private fun confirm(message: String, action: () -> Unit) { AlertDialog.Builder(this).setMessage(message).setNegativeButton(android.R.string.cancel, null).setPositiveButton(android.R.string.ok) { _, _ -> action() }.show() }
    private fun addChild(editing: Child? = null) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 0, 24, 0) }
        val name = EditText(this).apply { hint = tr("اسم مختصر", "Kurzname"); setText(editing?.name.orEmpty()) }; val grade = EditText(this).apply { hint = tr("الصف", "Klasse"); setText(editing?.grade.orEmpty()) }; box.addView(name); box.addView(grade)
        val dialog = AlertDialog.Builder(this).setTitle(if(editing == null) tr("ملف جديد", "Neues Profil") else tr("تعديل الملف", "Profil bearbeiten")).setView(box).setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,null).create()
        dialog.setOnShowListener { dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener { if(mutate { if(editing == null) it.addChild(name.text.toString(), grade.text.toString()) else it.editChild(editing,name.text.toString(),grade.text.toString()) }) dialog.dismiss() } }; dialog.show()
    }
    private fun addSource(id: String) {
        val input = EditText(this).apply { hint = tr("اسم مختصر للمصدر (بدون كلمة مرور)", "Kurzname der Quelle (kein Passwort)") }
        val kinds = SourceKind.values()
        AlertDialog.Builder(this).setTitle(tr("نوع المصدر", "Quellentyp")).setItems(kinds.map { it.name }.toTypedArray()) { _, i ->
            val dialog = AlertDialog.Builder(this).setTitle(kinds[i].name).setView(input)
                .setNegativeButton(android.R.string.cancel, null).setPositiveButton(android.R.string.ok, null).create()
            dialog.setOnShowListener { dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                if (mutate { it.addSource(id, kinds[i], input.text.toString()) }) dialog.dismiss()
            } }; dialog.show()
        }.show()
    }
    private fun addTask(id: String, source: FamilySource? = null, editing: FamilyTask? = null, draft: SchoolDay.Notice? = null) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 0, 24, 0) }
        val title = EditText(this).apply { hint = tr("عنوان المهمة", "Titel"); setText(editing?.title ?: draft?.text.orEmpty()) }; box.addView(title)
        val ref = if (source != null) EditText(this).apply { hint = tr("مرجع ثابت للمهمة (مثال: Math-01)", "Stabile Referenz (z. B. Math-01)"); box.addView(this) } else null
        var chosen = editing?.kind ?: draft?.let(SchoolDay::kind) ?: Kind.HOMEWORK; var due: LocalDate? = editing?.due
        val type = HamzaUi.secondaryButton(this, kind(chosen)); box.addView(type)
        type.setOnClickListener { val kinds = Kind.values(); AlertDialog.Builder(this).setItems(kinds.map { kind(it) }.toTypedArray()) { _, i -> chosen = kinds[i]; type.text = kind(chosen) }.show() }
        val date = HamzaUi.secondaryButton(this, due?.toString() ?: tr("تاريخ اختياري", "Optionales Datum")); box.addView(date)
        date.setOnClickListener { val n = due ?: LocalDate.now(); DatePickerDialog(this, { _, y, m, d -> due = LocalDate.of(y,m+1,d); date.text = due.toString() }, n.year,n.monthValue-1,n.dayOfMonth).show() }
        box.addView(HamzaUi.secondaryButton(this,tr("إزالة التاريخ", "Datum entfernen")).apply { setOnClickListener { due = null; date.text = tr("تاريخ اختياري", "Optionales Datum") } })
        val dialog = AlertDialog.Builder(this).setTitle(if(editing == null) tr("إضافة مهمة", "Eintrag hinzufügen") else tr("تعديل المهمة", "Eintrag bearbeiten")).setView(box).setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,null).create()
        dialog.setOnShowListener { dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            if (source == null) {
                if (mutate { if(editing == null) it.addTask(id,title.text.toString(),chosen,due) else it.editManualTask(editing,title.text.toString(),chosen,due) }) dialog.dismiss()
            } else {
                val reference = ref!!.text.toString().trim()
                val text = title.text.toString().trim()
                val selectedKind = chosen; val selectedDue = due
                if (reference.isBlank() || reference.length > 160 || text.isBlank() || text.length > 200) {
                    Toast.makeText(this, tr("راجع العنوان والمرجع", "Titel und Referenz prüfen"), Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                val state = try { store.read() } catch (e: Exception) {
                    Toast.makeText(this, tr("تعذر قراءة البيانات", "Daten nicht lesbar"), Toast.LENGTH_LONG).show(); return@setOnClickListener
                }
                val owner = state.children.firstOrNull { it.id == id } ?: return@setOnClickListener
                val previous = state.tasks.firstOrNull { it.sourceId == source.id && it.externalRef == reference }
                val old = previous?.let { "\n" + tr("السابق: ", "Bisher: ") + "${it.title} · ${kind(it.kind)} · ${it.due ?: tr("بلا موعد", "Ohne Datum")}" }.orEmpty()
                confirm("${owner.name} · ${source.label}\n$text · ${kind(selectedKind)} · ${selectedDue ?: tr("بلا موعد", "Ohne Datum")}$old\n" +
                    tr("تأكيد استيراد يدوي؟ تغيير المهمة يعيد فتحها للمراجعة.", "Manuellen Import bestätigen? Änderungen öffnen den Eintrag erneut.")) {
                    if (mutate { it.importReviewed(id, source.id, reference, text, selectedKind, selectedDue, previous) }) dialog.dismiss()
                }
            }
        } }; dialog.show()
    }
}
