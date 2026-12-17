package ly.anoma.hex.typing

/** Hand-written aliases for common informal Roman spellings. No external corpus or model. */
internal object Romanized {
    val languages = listOf("hi", "bn", "ru")

    // shortcut: exact aliases for common words, expand only with native-speaker review and a typing replay.
    fun aliases(language: String): Map<String, String> = when (language) {
        "hi" -> mapOf(
            "namaste" to "नमस्ते", "namaskar" to "नमस्कार", "shukriya" to "शुक्रिया", "dhanyavaad" to "धन्यवाद",
            "dhanyavad" to "धन्यवाद", "haan" to "हाँ", "nahi" to "नहीं", "nahin" to "नहीं",
            "kaise" to "कैसे", "kaisi" to "कैसी", "kya" to "क्या", "kyun" to "क्यों", "kyon" to "क्यों",
            "kaun" to "कौन", "kahan" to "कहाँ", "kab" to "कब", "achha" to "अच्छा", "accha" to "अच्छा",
            "thik" to "ठीक", "theek" to "ठीक", "aap" to "आप", "tum" to "तुम", "main" to "मैं",
            "mera" to "मेरा", "meri" to "मेरी", "hum" to "हम", "hai" to "है", "hain" to "हैं",
            "hoon" to "हूँ", "ghar" to "घर", "paani" to "पानी", "pani" to "पानी", "dost" to "दोस्त",
            "chai" to "चाय", "khana" to "खाना", "kitna" to "कितना", "bahut" to "बहुत", "phir" to "फिर",
            "milte" to "मिलते", "chalo" to "चलो", "zaroor" to "ज़रूर", "maaf" to "माफ़",
        )
        "bn" -> mapOf(
            "nomoshkar" to "নমস্কার", "namaskar" to "নমস্কার", "dhonnobad" to "ধন্যবাদ",
            "dhanyabad" to "ধন্যবাদ", "assalamualaikum" to "আসসালামু আলাইকুম",
            "ami" to "আমি", "tumi" to "তুমি", "apni" to "আপনি", "amar" to "আমার", "tomar" to "তোমার",
            "apnar" to "আপনার", "bhalo" to "ভালো", "valo" to "ভালো", "achhi" to "আছি", "achi" to "আছি",
            "acho" to "আছো", "achen" to "আছেন", "kemon" to "কেমন", "keno" to "কেন", "kothay" to "কোথায়",
            "kokhon" to "কখন", "kobe" to "কবে", "ha" to "হ্যাঁ", "hyan" to "হ্যাঁ", "na" to "না",
            "pani" to "পানি", "jol" to "জল", "cha" to "চা", "bari" to "বাড়ি", "bondhu" to "বন্ধু",
            "khub" to "খুব", "ajke" to "আজকে", "kalke" to "কালকে", "abar" to "আবার",
            "dekha" to "দেখা", "bangla" to "বাংলা",
        )
        "ru" -> mapOf(
            "privet" to "привет", "zdravstvuyte" to "здравствуйте", "spasibo" to "спасибо",
            "pozhaluysta" to "пожалуйста", "pozhalujsta" to "пожалуйста", "poka" to "пока", "da" to "да",
            "net" to "нет", "kak" to "как", "dela" to "дела", "horosho" to "хорошо", "khorosho" to "хорошо",
            "ochen" to "очень", "chto" to "что", "gde" to "где", "kogda" to "когда", "pochemu" to "почему",
            "segodnya" to "сегодня", "zavtra" to "завтра", "vchera" to "вчера", "dom" to "дом",
            "voda" to "вода", "chai" to "чай", "drug" to "друг", "mozhno" to "можно", "nado" to "надо",
            "izvini" to "извини", "izvinite" to "извините", "ponimayu" to "понимаю", "konechno" to "конечно",
        )
        else -> emptyMap()
    }
}