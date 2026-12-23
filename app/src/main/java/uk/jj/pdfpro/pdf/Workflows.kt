package uk.jj.pdfpro.pdf

import org.json.JSONArray
import org.json.JSONObject
import uk.jj.pdfpro.App
import uk.jj.pdfpro.extras.Ocr
import java.io.File

/**
 * Saved workflows: a named list of steps run one after another on any number of PDFs, for example
 * make searchable, then compress, then remove hidden data. Each step writes a new temporary file;
 * the original is never changed and the result is saved next to the other outputs.
 */
object Workflows {
    class Step(val kind: String, val params: JSONObject = JSONObject()) {
        fun toJson(): JSONObject = JSONObject().put("kind", kind).put("params", params)
        val title: String get() = when (kind) {
            "ocr" -> "Make searchable (${uk.jj.pdfpro.extras.Ocr.label(params.optString("script", "Latin"))})"
            "compress" -> "Compress (" + listOf("light", "balanced", "smallest")[params.optInt("level", 1).coerceIn(0, 2)] + ")"
            "watermark" -> "Watermark “${params.optString("text", "DRAFT")}”"
            "numbers" -> "Page numbers"
            "headerfooter" -> "Header and footer"
            "clean" -> if (params.optBoolean("comments")) "Remove hidden data and comments" else "Remove hidden data"
            "flatten" -> "Flatten notes and forms"
            "protect" -> "Add a password"
            else -> kind
        }
    }

    class Workflow(val name: String, val steps: List<Step>) {
        fun toJson(): JSONObject = JSONObject().put("name", name).put("steps", JSONArray(steps.map { it.toJson() }))
    }

    /** Steps that can be added, with their default settings. */
    val KINDS = listOf(
        "ocr" to "Make searchable (OCR)", "compress" to "Compress", "clean" to "Remove hidden data",
        "watermark" to "Watermark", "numbers" to "Page numbers", "headerfooter" to "Header and footer",
        "flatten" to "Flatten", "protect" to "Add a password",
    )

    private val STARTERS = listOf(
        Workflow("Ready to email", listOf(Step("compress", JSONObject().put("level", 1)), Step("clean"))),
        Workflow("Archive a scan", listOf(Step("ocr", JSONObject().put("script", "Latin")), Step("compress", JSONObject().put("level", 1)))),
        Workflow("Draft for review", listOf(Step("watermark", JSONObject().put("text", "DRAFT")), Step("numbers"))),
    )

    fun all(): List<Workflow> {
        val raw = App.prefs.str("workflows")
        if (raw.isBlank()) return STARTERS
        // Older versions kept the password inside the workflow; move it into protected storage once.
        if (raw.contains("\"password\"")) runCatching { save(parse(raw)) }
        return parse(App.prefs.str("workflows"))
    }

    private fun parse(raw: String): List<Workflow> {
        return runCatching {
            val a = JSONArray(raw)
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i); val s = o.getJSONArray("steps")
                Workflow(o.optString("name", "Workflow"), (0 until s.length()).map { k -> s.getJSONObject(k).let { Step(it.getString("kind"), it.optJSONObject("params") ?: JSONObject()) } })
            }
        }.getOrDefault(STARTERS)
    }

    /** Saves workflows; a remembered password goes to Keystore-protected storage, never into the workflow itself. */
    fun save(list: List<Workflow>) {
        for (wf in list) for (step in wf.steps) if (step.kind == "protect") {
            val pw = step.params.optString("password")
            if (pw.isNotEmpty()) {
                val id = step.params.optString("secret").ifEmpty { java.util.UUID.randomUUID().toString() }
                uk.jj.pdfpro.security.SecretBox.put("workflow:$id", pw)
                step.params.put("secret", id)
            }
            step.params.remove("password")
        }
        App.prefs.set("workflows", JSONArray(list.map { it.toJson() }).toString())
    }

    fun passwordFor(step: Step): String = step.params.optString("password").ifEmpty { step.params.optString("secret").takeIf { it.isNotEmpty() }?.let { uk.jj.pdfpro.security.SecretBox.get("workflow:$it") }.orEmpty() }

    /** Runs [wf] on [input] and writes the finished PDF to [output]. [progress] gets (step, steps). */
    suspend fun run(wf: Workflow, input: File, output: File, password: String?, progress: (Int, Int) -> Unit) {
        val work = File(App.instance.cacheDir, "workflow-${System.nanoTime()}").apply { mkdirs() }
        try {
            var current = input
            var pw = password
            wf.steps.forEachIndexed { i, step ->
                uk.jj.pdfpro.ui.ToolJobs.checkpoint()
                progress(i, wf.steps.size)
                val next = File(work, "step-$i.pdf")
                val p = step.params
                when (step.kind) {
                    "ocr" -> Ocr.makeSearchable(current.path, next.path, { _, _ -> }, p.optString("script", "Latin"), "", pw)
                    "compress" -> if (PdfTools.compress(current.path, next.path, p.optInt("level", 1), password = pw) <= 0) current.copyTo(next, overwrite = true)
                    "watermark" -> PdfTools.watermark(current.path, next.path, p.optString("text", "DRAFT"), 64f, 0.18f, 45f, 0xFFB91C1C.toInt(), pw)
                    "numbers" -> PdfTools.pageNumbers(current.path, next.path, 0, 1, p.optString("format", "Page {n} of {total}"), 10f, false, pw)
                    "headerfooter" -> PdfTools.headerFooter(current.path, next.path, p.optString("header"), p.optString("footer"), 9f, pw)
                    "clean" -> PdfTools.sanitise(current.path, next.path, pw, p.optBoolean("comments"))
                    "flatten" -> PdfTools.flatten(current.path, next.path, pw)
                    "protect" -> { val newPw = passwordFor(step); check(newPw.length >= 4) { "Enter the password for this workflow's Add a password step again" }; PdfTools.protect(current.path, next.path, newPw, "", true, true, true, true, pw); pw = newPw }
                    else -> current.copyTo(next, overwrite = true)
                }
                check(next.isFile && next.length() > 0) { "${step.title} did not produce a file" }
                current = next
            }
            progress(wf.steps.size, wf.steps.size)
            current.copyTo(output, overwrite = false)
        } finally { work.deleteRecursively() }
    }
}
