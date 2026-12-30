package `in`.home.tvremote

import java.text.Normalizer

/** Marathi script to everyday English spelling: "गणपती आरती" becomes "ganpati aarti". Sounds only, no translation. */
object EnglishLetters {
    private val CONSONANTS = mapOf(
        "क" to "k", "ख" to "kh", "ग" to "g", "घ" to "gh", "ङ" to "n", "च" to "ch", "छ" to "chh", "ज" to "j",
        "झ" to "jh", "ञ" to "n", "ट" to "t", "ठ" to "th", "ड" to "d", "ढ" to "dh", "ण" to "n", "त" to "t",
        "थ" to "th", "द" to "d", "ध" to "dh", "न" to "n", "प" to "p", "फ" to "f", "ब" to "b", "भ" to "bh",
        "म" to "m", "य" to "y", "र" to "r", "ल" to "l", "व" to "v", "श" to "sh", "ष" to "sh", "स" to "s",
        "ह" to "h", "ळ" to "l",
    )
    private val NUKTA = mapOf("ज" to "z", "ड" to "r", "ढ" to "rh")
    private val VOWELS = mapOf(
        "अ" to "a", "आ" to "a", "इ" to "i", "ई" to "i", "उ" to "u", "ऊ" to "u", "ऋ" to "ru", "ए" to "e",
        "ऐ" to "ai", "ओ" to "o", "औ" to "au", "ऑ" to "o", "ॲ" to "a", "ऍ" to "a",
    )
    private val SIGNS = mapOf(
        "ा" to "a", "ि" to "i", "ी" to "i", "ु" to "u", "ू" to "u", "ृ" to "ru", "े" to "e", "ै" to "ai",
        "ो" to "o", "ौ" to "au", "ॉ" to "o", "ॅ" to "a",
    )
    private const val VIRAMA = "\u094d"
    private const val NUKTA_SIGN = "\u093c"

    // English words that speech recognition writes in Marathi script.
    private val ENGLISH = listOf(
        "यूट्यूब" to "youtube", "युट्युब" to "youtube", "न्यूज" to "news", "न्यूज़" to "news", "व्हिडिओ" to "video",
        "व्हिडीओ" to "video", "वीडियो" to "video", "मूवी" to "movie", "मुव्ही" to "movie", "मूव्ही" to "movie",
        "लाईव्ह" to "live", "लाइव्ह" to "live", "लाइव" to "live", "फुल" to "full", "फूल" to "full",
        "कॉमेडी" to "comedy", "मॅच" to "match", "सिरीयल" to "serial", "सिरियल" to "serial", "एपिसोड" to "episode",
        "ट्रेलर" to "trailer", "योगा" to "yoga", "रेसिपी" to "recipe", "टीव्ही" to "tv", "इंडिया" to "india",
        "क्रिकेट" to "cricket", "सॉंग" to "song", "सॉन्ग" to "song", "साँग" to "song", "सॉंग्स" to "songs",
        "सॉन्ग्स" to "songs", "साँग्स" to "songs", "ओल्ड" to "old", "न्यू" to "new", "लेटेस्ट" to "latest",
        "बेस्ट" to "best", "टॉप" to "top", "हिट्स" to "hits", "हिट" to "hit", "हिंदी" to "hindi",
        "हिन्दी" to "hindi", "इंग्लिश" to "english", "इंग्लीश" to "english", "बॉलिवूड" to "bollywood", "बॉलीवूड" to "bollywood",
        "बॉलीवुड" to "bollywood", "मूवीज" to "movies", "मुव्हीज" to "movies", "मूव्हीज" to "movies", "फिल्म" to "film",
        "म्युझिक" to "music", "म्यूझिक" to "music", "म्युजिक" to "music", "म्यूजिक" to "music", "डान्स" to "dance",
        "डांस" to "dance", "शो" to "show", "शॉर्ट्स" to "shorts", "चॅनल" to "channel", "चॅनेल" to "channel",
        "चैनल" to "channel", "विडिओ" to "video", "व्हिडियो" to "video", "वीडिओ" to "video", "व्हिडिओज" to "videos",
        "व्हिडीओज" to "videos", "वीडियोज" to "videos", "ऑफिशियल" to "official", "ऑफिशिअल" to "official", "एपिसोड्स" to "episodes",
        "पार्ट" to "part", "सीझन" to "season", "सीजन" to "season", "हायलाइट्स" to "highlights", "हायलाईट्स" to "highlights",
        "स्कोअर" to "score", "स्कोर" to "score", "आयपीएल" to "ipl", "आईपीएल" to "ipl", "वर्ल्ड" to "world",
        "कप" to "cup", "टुडे" to "today", "ब्रेकिंग" to "breaking", "वेदर" to "weather", "पॉडकास्ट" to "podcast",
        "इंटरव्ह्यू" to "interview", "इंटरव्यू" to "interview", "स्पीच" to "speech", "मोटिवेशन" to "motivation", "मोटिवेशनल" to "motivational",
        "हेल्थ" to "health", "एक्सरसाइज" to "exercise", "एक्सरसाईज" to "exercise", "वर्कआउट" to "workout", "मेडिटेशन" to "meditation",
        "डॉक्टर" to "doctor", "कुकिंग" to "cooking", "केक" to "cake", "पिझ्झा" to "pizza", "पिज्जा" to "pizza",
        "चिकन" to "chicken", "पनीर" to "paneer", "बिर्याणी" to "biryani", "बिरयानी" to "biryani", "ट्रॅव्हल" to "travel",
        "व्लॉग" to "vlog", "व्हलॉग" to "vlog", "ब्लॉग" to "blog", "कार्टून" to "cartoon", "किड्स" to "kids",
        "स्टोरी" to "story", "स्टोरीज" to "stories", "ॲक्शन" to "action", "अॅक्शन" to "action", "हॉरर" to "horror",
        "रोमँटिक" to "romantic", "थ्रिलर" to "thriller", "रिमिक्स" to "remix", "डीजे" to "dj", "कराओके" to "karaoke",
        "इन्स्ट्रुमेंटल" to "instrumental", "क्लासिकल" to "classical", "लिरिक्स" to "lyrics", "स्टेटस" to "status", "सुपर" to "super",
        "स्टार" to "star", "झी" to "zee", "सोनी" to "sony", "कलर्स" to "colors", "नेटफ्लिक्स" to "netflix",
        "गूगल" to "google", "गुगल" to "google", "मोबाईल" to "mobile", "मोबाइल" to "mobile", "फोन" to "phone",
        "रिव्ह्यू" to "review", "रिव्यू" to "review", "प्राइस" to "price", "गोल्ड" to "gold", "मार्केट" to "market",
        "शेअर" to "share", "शेयर" to "share", "स्टॉक" to "stock", "इलेक्शन" to "election", "टेम्पल" to "temple",
        "फुटबॉल" to "football", "टेनिस" to "tennis", "कॉमेडि" to "comedy", "स्टँडअप" to "standup", "गार्डन" to "garden",
        "ड्रॉइंग" to "drawing", "क्लास" to "class", "स्कूल" to "school", "टेस्ट" to "test", "डे" to "day",
        "इन" to "in", "अँड" to "and", "ऑफ" to "of", "फॉर" to "for", "हाऊ" to "how",
        "टू" to "to",
    ).associate { (marathi, english) -> Normalizer.normalize(marathi, Normalizer.Form.NFD) to english }

    private class Consonant(val letter: String, val sound: String)

    /** The consonants before a vowel, the vowel, whether it is an unwritten "a", and a nasal or "h" after it. */
    private class Syllable(val consonants: List<Consonant>, var vowel: String, val bare: Boolean = false, var tail: String = "")

    private fun syllables(word: String): List<Syllable> {
        val out = mutableListOf<Syllable>()
        val chars = word.map { it.toString() }
        var i = 0
        while (i < chars.size) {
            val ch = chars[i]
            val vowel = VOWELS[ch]
            if (vowel != null) {
                out += Syllable(emptyList(), if (ch == "आ" && out.isEmpty()) "aa" else vowel)
            } else if (ch in CONSONANTS) {
                val cluster = mutableListOf<Consonant>()
                var ended = false
                while (true) {
                    val letter = chars[i]
                    var sound = CONSONANTS.getValue(letter)
                    if (chars.getOrNull(i + 1) == NUKTA_SIGN) { sound = NUKTA[letter] ?: sound; i++ }
                    cluster += Consonant(letter, sound)
                    if (chars.getOrNull(i + 1) != VIRAMA) break
                    i++
                    if (chars.getOrNull(i + 1) !in CONSONANTS) { ended = true; break }
                    i++
                }
                val sign = SIGNS[chars.getOrNull(i + 1)]
                if (sign != null) i++
                out += Syllable(cluster, if (ended) "" else sign ?: "a", bare = sign == null && !ended)
            } else if ((ch == "ं" || ch == "ँ") && out.isNotEmpty()) out.last().tail = "n"
            else if (ch == "ः" && out.isNotEmpty()) out.last().tail = "h"
            i++
        }
        return out
    }

    private fun word(word: String): String {
        ENGLISH[word]?.let { return it }
        val s = syllables(word)
        val end = s.lastOrNull() ?: return ""
        // The unwritten "a" is silent at the end of a word, except after clusters such as "mitra".
        if (s.size > 1 && end.bare && end.tail.isEmpty() && !(end.consonants.size > 1 && end.consonants.last().letter in "यरवणन")) end.vowel = ""
        // It is also silent between two spoken syllables: ga-na-pa-ti becomes ganpati.
        for (i in 1 until s.size - 1) {
            val (before, now, after) = Triple(s[i - 1], s[i], s[i + 1])
            val lightAfter = after.consonants.size == 1 || (after.consonants.size == 2 && after.consonants[1].letter == "य")
            if (now.bare && now.tail.isEmpty() && now.consonants.size == 1 && before.vowel.isNotEmpty() && before.tail.isEmpty() &&
                after.vowel.isNotEmpty() && lightAfter) now.vowel = ""
        }
        return s.mapIndexed { i, x ->
            val next = s.getOrNull(i + 1)?.consonants?.firstOrNull()?.sound.orEmpty()
            val tail = if (x.tail == "n" && next.isNotEmpty() && next[0] in "pbmf") "m" else x.tail
            x.consonants.joinToString("") { it.sound }.replaceFirst("jn", "dny").replaceFirst(Regex("(sh|s)v"), "$1w") + x.vowel + tail
        }.joinToString("")
    }

    fun from(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)
        .replace("ॐ", "om").replace(Regex("[।॥]"), " ")
        .replace(Regex("[०-९]")) { (it.value[0] - '०').toString() }
        .replace(Regex("[\u0900-\u097f]+")) { word(it.value) }
        .let { Normalizer.normalize(it, Normalizer.Form.NFC) }
        .replace(Regex("[\u200b-\u200d]"), "").replace(Regex("\\s+"), " ").trim()
}
