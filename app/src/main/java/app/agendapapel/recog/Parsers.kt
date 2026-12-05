package app.agendapapel.recog

/** Interpreta horas escritas a mano: "15:30", "1530", "9.15", "9hs", "9 pm", "15". */
object TimeParser {
    private val re = Regex("""^(\d{1,2})(?:[:.,;h ]+(\d{2}))?\s*(hs|h|am|pm)?$""")
    private val compact = Regex("""^(\d{1,2})(\d{2})\s*(hs|h|am|pm)?$""")

    fun parse(raw: String): Int? {
        var s = raw.trim().lowercase()
            .replace('o', '0').replace('l', '1').replace('i', '1').replace('|', '1')
            .replace("hrs", "hs").replace("’", "").replace("'", "")
            .replace(Regex("\\s+"), " ")
        // "a.m." / "p.m."
        s = s.replace("a.m.", "am").replace("p.m.", "pm").replace("a. m.", "am").replace("p. m.", "pm")
        s = s.trimEnd('.', ',')
        val m = compact.matchEntire(s) ?: re.matchEntire(s) ?: return null
        var h = m.groupValues[1].toIntOrNull() ?: return null
        val min = m.groupValues[2].ifEmpty { "0" }.toIntOrNull() ?: return null
        when (m.groupValues[3]) {
            "pm" -> if (h in 1..11) h += 12
            "am" -> if (h == 12) h = 0
        }
        if (h !in 0..23 || min !in 0..59) return null
        return h * 60 + min
    }

    fun parseFirst(candidates: List<String>): Pair<String, Int>? {
        for (c in candidates) parse(c)?.let { return c to it }
        return null
    }

    fun format(minutes: Int) = "%02d:%02d".format(minutes / 60, minutes % 60)
}

/** Interpreta montos al estilo argentino: "12.500", "1.250,50", "$300", "-200". */
object AmountParser {
    fun parse(raw: String): Double? {
        var s = raw.trim().lowercase()
            .replace('o', '0').replace('l', '1').replace('s', '5')
            .replace("$", "").replace(" ", "")
        val negative = s.startsWith("-") || s.startsWith("−")
        s = s.trimStart('-', '−', '+')
        if (s.isEmpty() || !s.all { it.isDigit() || it == '.' || it == ',' }) return null
        val normalized = when {
            s.contains(',') -> s.replace(".", "").replace(',', '.')
            Regex("""^\d{1,3}(\.\d{3})+$""").matches(s) -> s.replace(".", "")
            else -> s
        }
        val v = normalized.toDoubleOrNull() ?: return null
        return if (negative) -v else v
    }

    fun parseFirst(candidates: List<String>): Double? {
        for (c in candidates) parse(c)?.let { return it }
        return null
    }

    fun format(v: Double): String {
        val nf = java.text.NumberFormat.getNumberInstance(java.util.Locale("es", "AR"))
        nf.maximumFractionDigits = 2
        nf.minimumFractionDigits = if (v % 1.0 == 0.0) 0 else 2
        return "$ " + nf.format(v)
    }
}
