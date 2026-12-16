package app.lifeos.memory

import java.text.Normalizer
import java.util.Locale
import kotlin.math.sqrt

/**
 * A small domain model. Each axis groups equivalent terms, related concepts and translations.
 * Unknown terms are left to full-text search rather than assigned an arbitrary similarity.
 */
internal object SemanticSearch {
    private val groups = listOf(
        "deadline due cutoff submission जमा अंतिम तिथि समयसीमा గడువు సమర్పణ చివరి తేదీ",
        "payment fee bill invoice dues शुल्क भुगतान बिल రుసుము చెల్లింపు బిల్లు",
        "doctor hospital appointment clinic physician चिकित्सक डॉक्टर अस्पताल అపాయింట్‌మెంట్ ఆసుపత్రి వైద్యుడు",
        "meeting conference meetup call बैठक सम्मेलन मीटिंग సమావేశం సదస్సు మీటింగ్",
        "assignment homework coursework exercise गृहकार्य असाइनमेंट హోంవర్క్ అభ్యాసం",
        "exam examination test assessment परीक्षा इम्तिहान పరీక్ష మూల్యాంకనం",
        "travel trip journey ticket flight यात्रा टिकट उड़ान ప్రయాణం టికెట్ విమానం",
        "application registration signup enrollment admission आवेदन पंजीकरण दाखिला దరఖాస్తు నమోదు ప్రవేశం",
        "job work hiring employment नौकरी रोजगार भर्ती ఉద్యోగం నియామకం పని",
        "resume cv portfolio biodata बायोडाटा रिज़्यूमे రెజ్యూమ్ జీవనవివరాలు",
        "security cybersecurity infosec phishing सुरक्षा साइबर ఫిషింగ్ భద్రత సైబర్",
        "shopping grocery groceries purchase खरीदारी किराना కొనుగోలు సరుకులు",
        "medicine medication prescription drug दवा औषधि మందు ఔషధం",
        "birthday anniversary celebration जन्मदिन सालगिरह పుట్టినరోజు వార్షికోత్సవం",
        "document file report paperwork दस्तावेज़ फ़ाइल रिपोर्ट పత్రం ఫైలు నివేదిక",
        "renewal expiry expiration validity नवीनीकरण समाप्ति పునరుద్ధరణ గడువుముగింపు",
        "address location venue place पता स्थान చిరునామా ప్రదేశం",
        "receipt proof confirmation acknowledgement रसीद प्रमाण రసీదు రుజువు",
        "bank loan credit finance बैंक ऋण वित्त బ్యాంకు రుణం ఆర్థిక",
        "college university school campus कॉलेज विश्वविद्यालय विद्यालय కళాశాల విశ్వవిద్యాలయం పాఠశాల",
        "hackathon coding competition contest हैकाथॉन प्रतियोगिता హ్యాకథాన్ పోటీ",
        "reminder alert notification alarm अनुस्मारक सूचना గుర్తు నోటిఫికేషన్ హెచ్చరిక",
        "task chore errand todo काम कार्य పని పనులు కార్యం",
        "rent lease landlord tenancy किराया मकानमालिक అద్దె కౌలు",
        "birthday gift present उपहार तोहफा బహుమతి కానుక",
        "flight airport boarding airline हवाईअड्डा विमानాశ్రయం బోర్డింగ్"
    )
    private val words = Regex("[\\p{L}\\p{M}\\p{N}]+")
    private val vocabulary = buildMap {
        groups.forEachIndexed { axis, group ->
            group.split(' ').forEach { term -> putIfAbsent(term, axis) }
        }
    }

    fun embed(vararg fields: String): FloatArray {
        val vector = FloatArray(groups.size)
        fields.forEachIndexed { index, value ->
            val text = Normalizer.normalize(value.take(3500).lowercase(Locale.ROOT), Normalizer.Form.NFC)
            for (match in words.findAll(text)) {
                val word = match.value
                val axis = vocabulary[word] ?: vocabulary[word.removeSuffix("s")] ?: continue
                vector[axis] = maxOf(vector[axis], if (index == 0) 1f else 0.7f)
            }
        }
        val norm = sqrt(vector.sumOf { (it * it).toDouble() }).toFloat()
        if (norm > 0f) vector.indices.forEach { vector[it] /= norm }
        return vector
    }

    fun similarity(left: FloatArray, right: FloatArray): Float =
        left.indices.sumOf { (left[it] * right[it]).toDouble() }.toFloat()

    fun <T, K> rank(
        query: String,
        lexical: List<T>,
        recent: List<T>,
        key: (T) -> K,
        embed: (T) -> FloatArray
    ): List<T> {
        val intent = embed(query)
        if (intent.none { it > 0f }) return lexical
        val lexicalRank = lexical.withIndex().associate { key(it.value) to it.index }
        return (lexical + recent).distinctBy(key).mapNotNull { item ->
            val rank = lexicalRank[key(item)]
            val score = similarity(intent, embed(item))
            if (rank == null && score < 0.45f) null
            else item to ((rank?.let { 1f + 1f / (1 + it) } ?: 0f) + score)
        }.sortedByDescending { it.second }.map { it.first }
    }
}
