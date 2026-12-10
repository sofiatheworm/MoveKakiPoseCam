package com.movekaki.posecam.i18n

import com.movekaki.posecam.data.AccountError
import com.movekaki.posecam.data.AccountType
import com.movekaki.posecam.data.RoomError

/**
 * Words for accounts (create account, log in) and family game rooms, in 4 languages.
 * Use A.logIn the same way as T.startExercise. Every language must have every line.
 */
val A: AccountStrings
    get() = when (Language.current) {
        Lang.EN -> A_EN
        Lang.MS -> A_MS
        Lang.ZH -> A_ZH
        Lang.TA -> A_TA
    }

class AccountStrings(
    // ---- welcome, log in, create account ----
    val welcomeTitle: String,
    val welcomeSub: String,
    val logIn: String,
    val createAccount: String,
    val username: String,
    val usernameHelp: String,
    val password: String,
    val passwordHelp: String,
    val passwordAgain: String,
    val yourName: String,
    val whoFor: String,
    val patient: String,
    val patientInfo: String,
    val player: String,
    val playerInfo: String,
    val pleaseWait: String,
    val passwordsDiffer: String,
    val nameMissing: String,
    val logOut: String,
    val signedInAs: (name: String, username: String, type: String) -> String,
    val typePatient: String,
    val typePlayer: String,
    // ---- errors ----
    val errUsername: String,
    val errTaken: String,
    val errPasswordShort: String,
    val errWrongLogin: String,
    val errNoInternet: String,
    val errSignInOff: String,
    val errOther: (String) -> String,
    // ---- family game rooms ----
    val familyChip: String,
    val inviteTitle: String,
    val makingCode: String,
    val gameCode: String,
    val shareCode: String,
    val waitingFamily: String,
    val hasJoined: (String) -> String,
    val startRace: String,
    val joinGame: String,
    val joinTitle: String,
    val typeCode: String,
    val join: String,
    val waitingHost: (String) -> String,
    val roomNotFound: String,
    val roomFull: String,
    val roomStarted: String,
    val roomClosed: String,
    val playerHome: String,
    val notSavedPlayer: String,
    val home: String,
    val partner: String,
) {
    fun type(t: AccountType) = if (t == AccountType.PATIENT) typePatient else typePlayer

    fun error(e: AccountError, detail: String?) = when (e) {
        AccountError.USERNAME_INVALID -> errUsername
        AccountError.USERNAME_TAKEN -> errTaken
        AccountError.PASSWORD_SHORT -> errPasswordShort
        AccountError.WRONG_LOGIN -> errWrongLogin
        AccountError.NO_INTERNET -> errNoInternet
        AccountError.SIGN_IN_OFF -> errSignInOff
        AccountError.OTHER -> errOther(detail ?: "")
    }

    fun roomError(e: RoomError) = when (e) {
        RoomError.NOT_FOUND -> roomNotFound
        RoomError.FULL -> roomFull
        RoomError.STARTED -> roomStarted
        RoomError.NO_INTERNET -> errNoInternet
        RoomError.OTHER -> errOther("")
    }
}

// =====================================================================================
// English
// =====================================================================================
val A_EN = AccountStrings(
    welcomeTitle = "Welcome to MoveKaki! 🦦",
    welcomeSub = "Exercise with Kaki the otter, and race your family on the river.",
    logIn = "🔑  Log in",
    createAccount = "✨  Create account",
    username = "Username",
    usernameHelp = "3 to 20 small letters, numbers or _",
    password = "Password",
    passwordHelp = "At least 6 characters",
    passwordAgain = "Type the password again",
    yourName = "Your name",
    whoFor = "Who is this account for?",
    patient = "🧓  Patient",
    patientInfo = "Does the exercises from the physio. Results are sent to the physio.",
    player = "👨‍👩‍👧  Family player",
    playerInfo = "Plays games with a patient. Nothing is saved or sent to the physio.",
    pleaseWait = "Please wait…",
    passwordsDiffer = "The two passwords are not the same",
    nameMissing = "Please type your name",
    logOut = "🚪  Log out",
    signedInAs = { name, user, type -> "Logged in as $name (@$user), $type account" },
    typePatient = "patient",
    typePlayer = "family player",
    errUsername = "Username: use 3 to 20 small letters, numbers or _",
    errTaken = "This username is taken. Please choose another one.",
    errPasswordShort = "The password needs at least 6 characters",
    errWrongLogin = "Wrong username or password",
    errNoInternet = "No internet. Please check the connection.",
    errSignInOff = "Sign-in is not turned on in Firebase yet (Authentication > Email/Password)",
    errOther = { if (it.isBlank()) "Something went wrong. Please try again." else "Something went wrong: $it" },
    familyChip = "📱 Family",
    inviteTitle = "Play with family",
    makingCode = "Making a game code…",
    gameCode = "Game code",
    shareCode = "Your family member opens MoveKaki on their own phone, taps Join a game and types this code.",
    waitingFamily = "Waiting for your family to join…",
    hasJoined = { "✅ $it has joined!" },
    startRace = "▶  Start race",
    joinGame = "🎮  Join a game",
    joinTitle = "Join a game",
    typeCode = "Type the 4-digit game code",
    join = "Join",
    waitingHost = { "Waiting for $it to start the race…" },
    roomNotFound = "There is no game with this code",
    roomFull = "This game already has 2 players",
    roomStarted = "This game has already started",
    roomClosed = "The game was cancelled",
    playerHome = "Race on the river with your family member! Your results are not saved or sent to the physio.",
    notSavedPlayer = "Family player: this game is not saved",
    home = "🏠  Home",
    partner = "Partner",
)

// =====================================================================================
// Bahasa Melayu
// =====================================================================================
val A_MS = AccountStrings(
    welcomeTitle = "Selamat datang ke MoveKaki! 🦦",
    welcomeSub = "Bersenam dengan Kaki si memerang, dan berlumba dengan keluarga di sungai.",
    logIn = "🔑  Log masuk",
    createAccount = "✨  Buat akaun",
    username = "Nama pengguna",
    usernameHelp = "3 hingga 20 huruf kecil, nombor atau _",
    password = "Kata laluan",
    passwordHelp = "Sekurang-kurangnya 6 aksara",
    passwordAgain = "Taip kata laluan sekali lagi",
    yourName = "Nama anda",
    whoFor = "Akaun ini untuk siapa?",
    patient = "🧓  Pesakit",
    patientInfo = "Buat senaman daripada fisioterapis. Keputusan dihantar kepada fisioterapis.",
    player = "👨‍👩‍👧  Pemain keluarga",
    playerInfo = "Bermain dengan pesakit. Tiada apa-apa disimpan atau dihantar kepada fisioterapis.",
    pleaseWait = "Sila tunggu…",
    passwordsDiffer = "Kedua-dua kata laluan tidak sama",
    nameMissing = "Sila taip nama anda",
    logOut = "🚪  Log keluar",
    signedInAs = { name, user, type -> "Log masuk sebagai $name (@$user), akaun $type" },
    typePatient = "pesakit",
    typePlayer = "pemain keluarga",
    errUsername = "Nama pengguna: guna 3 hingga 20 huruf kecil, nombor atau _",
    errTaken = "Nama pengguna ini sudah diambil. Sila pilih yang lain.",
    errPasswordShort = "Kata laluan perlu sekurang-kurangnya 6 aksara",
    errWrongLogin = "Nama pengguna atau kata laluan salah",
    errNoInternet = "Tiada internet. Sila semak sambungan.",
    errSignInOff = "Log masuk belum dihidupkan dalam Firebase (Authentication > Email/Password)",
    errOther = { if (it.isBlank()) "Ada masalah. Sila cuba lagi." else "Ada masalah: $it" },
    familyChip = "📱 Keluarga",
    inviteTitle = "Main dengan keluarga",
    makingCode = "Sedang membuat kod permainan…",
    gameCode = "Kod permainan",
    shareCode = "Ahli keluarga buka MoveKaki di telefon mereka sendiri, tekan Sertai permainan dan taip kod ini.",
    waitingFamily = "Menunggu keluarga anda menyertai…",
    hasJoined = { "✅ $it sudah menyertai!" },
    startRace = "▶  Mula perlumbaan",
    joinGame = "🎮  Sertai permainan",
    joinTitle = "Sertai permainan",
    typeCode = "Taip kod permainan 4 digit",
    join = "Sertai",
    waitingHost = { "Menunggu $it memulakan perlumbaan…" },
    roomNotFound = "Tiada permainan dengan kod ini",
    roomFull = "Permainan ini sudah ada 2 pemain",
    roomStarted = "Permainan ini sudah bermula",
    roomClosed = "Permainan telah dibatalkan",
    playerHome = "Berlumba di sungai dengan ahli keluarga anda! Keputusan anda tidak disimpan atau dihantar kepada fisioterapis.",
    notSavedPlayer = "Pemain keluarga: permainan ini tidak disimpan",
    home = "🏠  Utama",
    partner = "Rakan",
)

// =====================================================================================
// 中文
// =====================================================================================
val A_ZH = AccountStrings(
    welcomeTitle = "欢迎来到 MoveKaki！🦦",
    welcomeSub = "和小水獭 Kaki 一起运动，还可以和家人在河上比赛划船。",
    logIn = "🔑  登录",
    createAccount = "✨  注册账号",
    username = "用户名",
    usernameHelp = "3 到 20 个小写字母、数字或 _",
    password = "密码",
    passwordHelp = "至少 6 个字符",
    passwordAgain = "再输入一次密码",
    yourName = "您的名字",
    whoFor = "这个账号是给谁用的？",
    patient = "🧓  病人",
    patientInfo = "做物理治疗师安排的运动。结果会发送给物理治疗师。",
    player = "👨‍👩‍👧  家人玩家",
    playerInfo = "陪病人一起玩游戏。不会保存，也不会发送给物理治疗师。",
    pleaseWait = "请稍等…",
    passwordsDiffer = "两次输入的密码不一样",
    nameMissing = "请输入您的名字",
    logOut = "🚪  退出登录",
    signedInAs = { name, user, type -> "已登录：$name (@$user)，${type}账号" },
    typePatient = "病人",
    typePlayer = "家人玩家",
    errUsername = "用户名：请用 3 到 20 个小写字母、数字或 _",
    errTaken = "这个用户名已被使用，请换一个。",
    errPasswordShort = "密码至少需要 6 个字符",
    errWrongLogin = "用户名或密码错误",
    errNoInternet = "没有网络，请检查连接。",
    errSignInOff = "Firebase 还没有开启登录功能（Authentication > Email/Password）",
    errOther = { if (it.isBlank()) "出了点问题，请再试一次。" else "出了点问题：$it" },
    familyChip = "📱 家人",
    inviteTitle = "和家人一起玩",
    makingCode = "正在生成游戏代码…",
    gameCode = "游戏代码",
    shareCode = "请家人在自己的手机上打开 MoveKaki，点“加入游戏”，然后输入这个代码。",
    waitingFamily = "正在等家人加入…",
    hasJoined = { "✅ $it 已加入！" },
    startRace = "▶  开始比赛",
    joinGame = "🎮  加入游戏",
    joinTitle = "加入游戏",
    typeCode = "输入 4 位数游戏代码",
    join = "加入",
    waitingHost = { "正在等 $it 开始比赛…" },
    roomNotFound = "没有这个代码的游戏",
    roomFull = "这个游戏已经有 2 位玩家了",
    roomStarted = "这个游戏已经开始了",
    roomClosed = "游戏已取消",
    playerHome = "和家人在河上比赛划船！您的结果不会保存，也不会发送给物理治疗师。",
    notSavedPlayer = "家人玩家：这局游戏不会保存",
    home = "🏠  主页",
    partner = "伙伴",
)

// =====================================================================================
// தமிழ்
// =====================================================================================
val A_TA = AccountStrings(
    welcomeTitle = "MoveKaki-க்கு வரவேற்கிறோம்! 🦦",
    welcomeSub = "Kaki நீர்நாயுடன் உடற்பயிற்சி செய்யுங்கள், குடும்பத்தினருடன் ஆற்றில் படகுப் போட்டி போடுங்கள்.",
    logIn = "🔑  உள்நுழைக",
    createAccount = "✨  கணக்கு உருவாக்கு",
    username = "பயனர் பெயர்",
    usernameHelp = "3 முதல் 20 சிறிய எழுத்துகள், எண்கள் அல்லது _",
    password = "கடவுச்சொல்",
    passwordHelp = "குறைந்தது 6 எழுத்துகள்",
    passwordAgain = "கடவுச்சொல்லை மீண்டும் தட்டச்சு செய்யுங்கள்",
    yourName = "உங்கள் பெயர்",
    whoFor = "இந்தக் கணக்கு யாருக்கு?",
    patient = "🧓  நோயாளி",
    patientInfo = "பிசியோதெரபிஸ்ட் தரும் பயிற்சிகளைச் செய்வார். முடிவுகள் பிசியோதெரபிஸ்டுக்கு அனுப்பப்படும்.",
    player = "👨‍👩‍👧  குடும்ப விளையாட்டாளர்",
    playerInfo = "நோயாளியுடன் விளையாடுவார். எதுவும் சேமிக்கப்படாது, பிசியோதெரபிஸ்டுக்கு அனுப்பப்படாது.",
    pleaseWait = "காத்திருங்கள்…",
    passwordsDiffer = "இரண்டு கடவுச்சொற்களும் ஒன்றாக இல்லை",
    nameMissing = "உங்கள் பெயரைத் தட்டச்சு செய்யுங்கள்",
    logOut = "🚪  வெளியேறு",
    signedInAs = { name, user, type -> "$name (@$user) ஆக உள்நுழைந்துள்ளீர்கள், $type கணக்கு" },
    typePatient = "நோயாளி",
    typePlayer = "குடும்ப விளையாட்டாளர்",
    errUsername = "பயனர் பெயர்: 3 முதல் 20 சிறிய எழுத்துகள், எண்கள் அல்லது _ பயன்படுத்துங்கள்",
    errTaken = "இந்தப் பயனர் பெயர் ஏற்கனவே உள்ளது. வேறொன்றைத் தேர்ந்தெடுங்கள்.",
    errPasswordShort = "கடவுச்சொல்லில் குறைந்தது 6 எழுத்துகள் வேண்டும்",
    errWrongLogin = "பயனர் பெயர் அல்லது கடவுச்சொல் தவறு",
    errNoInternet = "இணையம் இல்லை. இணைப்பைச் சரிபாருங்கள்.",
    errSignInOff = "Firebase-இல் உள்நுழைவு இன்னும் இயக்கப்படவில்லை (Authentication > Email/Password)",
    errOther = { if (it.isBlank()) "ஏதோ தவறு நடந்தது. மீண்டும் முயலுங்கள்." else "ஏதோ தவறு நடந்தது: $it" },
    familyChip = "📱 குடும்பம்",
    inviteTitle = "குடும்பத்துடன் விளையாடு",
    makingCode = "விளையாட்டுக் குறியீடு உருவாக்கப்படுகிறது…",
    gameCode = "விளையாட்டுக் குறியீடு",
    shareCode = "உங்கள் குடும்பத்தினர் தங்கள் கைபேசியில் MoveKaki-ஐத் திறந்து, விளையாட்டில் சேர் என்பதைத் தட்டி, இந்தக் குறியீட்டைத் தட்டச்சு செய்யட்டும்.",
    waitingFamily = "உங்கள் குடும்பத்தினர் சேரக் காத்திருக்கிறோம்…",
    hasJoined = { "✅ $it சேர்ந்துவிட்டார்!" },
    startRace = "▶  போட்டியைத் தொடங்கு",
    joinGame = "🎮  விளையாட்டில் சேர்",
    joinTitle = "விளையாட்டில் சேர்",
    typeCode = "4 இலக்க விளையாட்டுக் குறியீட்டைத் தட்டச்சு செய்யுங்கள்",
    join = "சேர்",
    waitingHost = { "$it போட்டியைத் தொடங்கக் காத்திருக்கிறோம்…" },
    roomNotFound = "இந்தக் குறியீட்டில் விளையாட்டு இல்லை",
    roomFull = "இந்த விளையாட்டில் ஏற்கனவே 2 பேர் உள்ளனர்",
    roomStarted = "இந்த விளையாட்டு ஏற்கனவே தொடங்கிவிட்டது",
    roomClosed = "விளையாட்டு ரத்து செய்யப்பட்டது",
    playerHome = "உங்கள் குடும்பத்தினருடன் ஆற்றில் படகுப் போட்டி! உங்கள் முடிவுகள் சேமிக்கப்படாது, பிசியோதெரபிஸ்டுக்கு அனுப்பப்படாது.",
    notSavedPlayer = "குடும்ப விளையாட்டாளர்: இந்த விளையாட்டு சேமிக்கப்படாது",
    home = "🏠  முகப்பு",
    partner = "துணை",
)