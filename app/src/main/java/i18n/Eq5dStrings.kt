package com.movekaki.posecam.i18n

/**
 * EQ-5D-5L questionnaire.
 *
 * The questions themselves (EQ_DIMENSIONS and the VAS lines) are the official UK English wording
 * and must not be changed or translated by us: EuroQol supplies official Malay, Chinese and Tamil
 * versions after you register at euroqol.org. Only the buttons and help text around the form
 * (Q below) are in 4 languages.
 */
class Eq5dDimension(val key: String, val heading: String, val options: List<String>)

val EQ_INTRO = "Under each heading, please tick the ONE box that best describes your health TODAY."

val EQ_DIMENSIONS = listOf(
    Eq5dDimension(
        "mobility", "MOBILITY",
        listOf(
            "I have no problems in walking about",
            "I have slight problems in walking about",
            "I have moderate problems in walking about",
            "I have severe problems in walking about",
            "I am unable to walk about",
        ),
    ),
    Eq5dDimension(
        "selfCare", "SELF-CARE",
        listOf(
            "I have no problems washing or dressing myself",
            "I have slight problems washing or dressing myself",
            "I have moderate problems washing or dressing myself",
            "I have severe problems washing or dressing myself",
            "I am unable to wash or dress myself",
        ),
    ),
    Eq5dDimension(
        "usualActivities", "USUAL ACTIVITIES (e.g. work, study, housework, family or leisure activities)",
        listOf(
            "I have no problems doing my usual activities",
            "I have slight problems doing my usual activities",
            "I have moderate problems doing my usual activities",
            "I have severe problems doing my usual activities",
            "I am unable to do my usual activities",
        ),
    ),
    Eq5dDimension(
        "pain", "PAIN / DISCOMFORT",
        listOf(
            "I have no pain or discomfort",
            "I have slight pain or discomfort",
            "I have moderate pain or discomfort",
            "I have severe pain or discomfort",
            "I have extreme pain or discomfort",
        ),
    ),
    Eq5dDimension(
        "anxiety", "ANXIETY / DEPRESSION",
        listOf(
            "I am not anxious or depressed",
            "I am slightly anxious or depressed",
            "I am moderately anxious or depressed",
            "I am severely anxious or depressed",
            "I am extremely anxious or depressed",
        ),
    ),
)

val EQ_VAS_LINES = listOf(
    "We would like to know how good or bad your health is TODAY.",
    "This scale is numbered from 0 to 100.",
    "100 means the best health you can imagine.\n0 means the worst health you can imagine.",
    "Tap or slide on the scale to show how your health is TODAY.",
)
const val EQ_VAS_BEST = "The best health\nyou can imagine"
const val EQ_VAS_WORST = "The worst health\nyou can imagine"
const val EQ_YOUR_HEALTH = "YOUR HEALTH TODAY ="

/** Buttons and help around the form, in 4 languages. */
val Q: Eq5dStrings
    get() = when (Language.current) {
        Lang.EN -> Q_EN
        Lang.MS -> Q_MS
        Lang.ZH -> Q_ZH
        Lang.TA -> Q_TA
    }

class Eq5dStrings(
    val homeButton: String,
    val title: String,
    val step: (Int, Int) -> String,
    val next: String,
    val previous: String,
    val submit: String,
    val pickOne: String,
    val tapScale: String,
    val saving: String,
    val thanksTitle: String,
    val thanksBody: String,
    val saveFailed: (String) -> String,
    val tryAgain: String,
    val done: String,
)

private val Q_EN = Eq5dStrings(
    homeButton = "📝  Health form",
    title = "Health form (EQ-5D)",
    step = { i, n -> "Question $i of $n" },
    next = "Next  ▶",
    previous = "◀  Back",
    submit = "✅  Send",
    pickOne = "Tap one answer to go on",
    tapScale = "Tap the scale first",
    saving = "Sending…",
    thanksTitle = "Thank you! 🎉",
    thanksBody = "Your physiotherapist can now see how you feel today.",
    saveFailed = { "Could not send: $it" },
    tryAgain = "🔄  Try again",
    done = "🏠  Done",
)

private val Q_MS = Eq5dStrings(
    homeButton = "📝  Borang kesihatan",
    title = "Borang kesihatan (EQ-5D)",
    step = { i, n -> "Soalan $i daripada $n" },
    next = "Seterusnya  ▶",
    previous = "◀  Kembali",
    submit = "✅  Hantar",
    pickOne = "Ketik satu jawapan untuk teruskan",
    tapScale = "Ketik skala dahulu",
    saving = "Menghantar…",
    thanksTitle = "Terima kasih! 🎉",
    thanksBody = "Ahli fisioterapi anda kini boleh melihat keadaan anda hari ini.",
    saveFailed = { "Tidak dapat dihantar: $it" },
    tryAgain = "🔄  Cuba lagi",
    done = "🏠  Selesai",
)

private val Q_ZH = Eq5dStrings(
    homeButton = "📝  健康问卷",
    title = "健康问卷 (EQ-5D)",
    step = { i, n -> "第 $i 题，共 $n 题" },
    next = "下一步  ▶",
    previous = "◀  返回",
    submit = "✅  提交",
    pickOne = "请选一个答案再继续",
    tapScale = "请先点一下刻度尺",
    saving = "正在提交…",
    thanksTitle = "谢谢您！🎉",
    thanksBody = "您的物理治疗师现在可以看到您今天的情况。",
    saveFailed = { "提交失败：$it" },
    tryAgain = "🔄  再试一次",
    done = "🏠  完成",
)

private val Q_TA = Eq5dStrings(
    homeButton = "📝  உடல்நலப் படிவம்",
    title = "உடல்நலப் படிவம் (EQ-5D)",
    step = { i, n -> "கேள்வி $i / $n" },
    next = "அடுத்து  ▶",
    previous = "◀  பின்செல்",
    submit = "✅  அனுப்பு",
    pickOne = "தொடர ஒரு பதிலைத் தட்டுங்கள்",
    tapScale = "முதலில் அளவுகோலைத் தட்டுங்கள்",
    saving = "அனுப்பப்படுகிறது…",
    thanksTitle = "நன்றி! 🎉",
    thanksBody = "இன்று நீங்கள் எப்படி இருக்கிறீர்கள் என்பதை உங்கள் பிசியோதெரபிஸ்ட் இப்போது பார்க்கலாம்.",
    saveFailed = { "அனுப்ப முடியவில்லை: $it" },
    tryAgain = "🔄  மீண்டும் முயலுங்கள்",
    done = "🏠  முடிந்தது",
)