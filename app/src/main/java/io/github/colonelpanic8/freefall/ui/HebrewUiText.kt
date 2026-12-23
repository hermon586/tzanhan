package io.github.colonelpanic8.freefall.ui

import io.github.colonelpanic8.freefall.auth.SkydiveUsage
import io.github.colonelpanic8.freefall.auth.SkydiveUsageFailure
import io.github.colonelpanic8.freefall.auth.SkydiveUsageWindow
import io.github.colonelpanic8.freefall.control.ShizukuControlHost

internal fun effortLabelHebrew(effort: String): String =
    when (effort) {
        "none" -> "ללא"
        "xlow" -> "מינימלי"
        "low" -> "נמוך"
        "medium" -> "בינוני"
        "high" -> "גבוה"
        else -> effort
    }

internal fun hebrewStatusText(raw: String): String =
    when {
        raw.endsWith("may have changed the phone.") && " Earlier inputs (" in raw -> {
            hebrewStatusText(raw.substringBefore(" Earlier inputs (")) + " בדוק אילו פעולות כבר בוצעו."
        }

        raw == ShizukuControlHost.ALLOWED -> {
            "Shizuku פעיל ומאושר לצנחן."
        }

        raw == ShizukuControlHost.NOT_ALLOWED -> {
            "Shizuku פעיל, אך צנחן עדיין לא אושר."
        }

        raw == ShizukuControlHost.SERVER_STOPPED -> {
            "Shizuku לא פועל. הפעל את Shizuku וחזור לצנחן."
        }

        raw == ShizukuControlHost.NOT_INSTALLED -> {
            "Shizuku לא מותקן. התקן והפעל את Shizuku כדי לאפשר שליטה במסך."
        }

        raw == ShizukuControlHost.UPDATE_SHIZUKU -> {
            "עדכן את Shizuku לגרסה 11 ומעלה כדי לאפשר שליטה במסך."
        }

        raw == ShizukuControlHost.PERMISSION_DENIED -> {
            "ההרשאה ל-Shizuku נדחתה. אשר את צנחן בתוך Shizuku ונסה שוב."
        }

        raw == ShizukuControlHost.SURFACE_REQUIRED -> {
            "פתח את צנחן פעם אחת כדי לאשר גישה ל-Shizuku."
        }

        raw == ShizukuControlHost.HELPER_TIMEOUT -> {
            "Shizuku לא הפעיל את שירות העזר של צנחן בזמן. אתחל את Shizuku ונסה שוב."
        }

        raw == ShizukuControlHost.HELPER_FRAME_TIMEOUT -> {
            "שירות העזר של Shizuku הפסיק להגיב בזמן צילום המסך. אתחל את Shizuku ונסה שוב."
        }

        raw == ShizukuControlHost.HELPER_STOPPED -> {
            "שירות העזר של צנחן נעצר. נסה שוב, או אתחל את Shizuku אם זה חוזר."
        }

        raw == ShizukuControlHost.HELPER_STOPPED_DURING_INPUT -> {
            "שירות העזר נעצר באמצע פעולה. בדוק את המסך ונסה שוב."
        }

        raw == ShizukuControlHost.HELPER_TIMEOUT_DURING_INPUT -> {
            "שירות העזר הפסיק להגיב באמצע פעולה. בדוק את המסך ונסה שוב."
        }

        raw == "Requires Android 11 or later." -> {
            "נדרש אנדרואיד 11 ומעלה."
        }

        raw == "Save Portal's token in settings to use Portal." -> {
            "שמור את אסימון Portal בהגדרות כדי להשתמש ב-Portal."
        }

        raw == "Portal rejected the saved token." -> {
            "Portal דחה את האסימון השמור."
        }

        raw.startsWith("Portal is not responding") -> {
            "Portal אינו מגיב מקומית."
        }

        raw.startsWith("Connected on port ") -> {
            "מחובר בפורט ${raw.removePrefix("Connected on port ").removeSuffix(".")}."
        }

        raw == "Last connection succeeded." -> {
            "החיבור האחרון הצליח."
        }

        raw == "This session has ended." -> {
            "הסשן הסתיים."
        }

        raw == "Microphone muted" -> {
            "המיקרופון מושתק"
        }

        raw == "The microphone is off in Freefall." -> {
            "המיקרופון כבוי בצנחן."
        }

        raw == "Allow Freefall to use the microphone." -> {
            "אשר לצנחן להשתמש במיקרופון."
        }

        raw == "Android did not allow background microphone access." -> {
            "אנדרואיד לא אפשר גישה למיקרופון ברקע."
        }

        raw == "The microphone could not start." -> {
            "לא ניתן להפעיל את המיקרופון."
        }

        raw == "Android has disabled microphone access." -> {
            "אנדרואיד חסם את הגישה למיקרופון."
        }

        raw == "Android is silencing Freefall's microphone." -> {
            "אנדרואיד משתיק את המיקרופון של צנחן."
        }

        raw == "No video sent" -> {
            "לא נשלח וידאו"
        }

        raw == "No audio sent" -> {
            "לא נשלח שמע"
        }

        raw == "No microphone signal" -> {
            "אין קליטת מיקרופון"
        }

        raw == "Waiting for the network…" -> {
            "ממתין לרשת…"
        }

        raw == "Early microphone started…" -> {
            "מפעיל את המיקרופון…"
        }

        raw == "First microphone buffer received…" -> {
            "המיקרופון פעיל…"
        }

        raw == "Preparing WebRTC…" -> {
            "מכין את חיבור השמע והמסך…"
        }

        raw == "Connecting to Skydive…" -> {
            "מתחבר ל-Skydive…"
        }

        raw == "Opening the secure connection…" -> {
            "פותח חיבור מאובטח…"
        }

        raw == "Starting Freefall…" -> {
            "מפעיל את צנחן…"
        }

        raw == "Connecting to the phone screen…" -> {
            "מתחבר למסך הטלפון…"
        }

        raw == "Listening and watching" -> {
            "מקשיב וצופה במסך"
        }

        raw == "Sending your message…" -> {
            "שולח את ההודעה שלך…"
        }

        raw == "Message received" -> {
            "ההודעה התקבלה"
        }

        raw == "Checking the action…" -> {
            "בודק את הפעולה…"
        }

        raw == "Waiting…" -> {
            "ממתין…"
        }

        raw == "Starting the background service…" -> {
            "מפעיל שירות רקע…"
        }

        raw == "Freefall has stopped." -> {
            "צנחן נעצר."
        }

        raw == "Freefall could not start. Try again." -> {
            "לא ניתן להפעיל את צנחן. נסה שוב."
        }

        raw == "Unlock the phone before using Freefall." -> {
            "בטל את נעילת הטלפון לפני השימוש בצנחן."
        }

        raw == "Android did not allow Freefall to run in the background." -> {
            "אנדרואיד לא אפשר לצנחן לרוץ ברקע."
        }

        raw == "Android did not allow Freefall to keep running in the background." -> {
            "אנדרואיד לא אפשר לצנחן להמשיך לרוץ ברקע."
        }

        raw == "Android stopped Freefall's background session service." -> {
            "אנדרואיד עצר את שירות הרקע של צנחן."
        }

        raw.startsWith("Android did not allow microphone access") -> {
            "אנדרואיד לא אפשר גישה למיקרופון. פתח את צנחן ובדוק את הרשאת המיקרופון."
        }

        raw == "Open Freefall to sign in to ChatGPT." -> {
            "פתח את צנחן כדי להתחבר לחשבון ChatGPT."
        }

        raw == "Turn on Live microphone in Freefall to use voice assistant." -> {
            "הפעל 'מיקרופון חי' בצנחן כדי להשתמש בעוזר הקולי."
        }

        raw == "Open Freefall to allow microphone access." -> {
            "פתח את צנחן כדי לאשר גישה למיקרופון."
        }

        raw.startsWith("Locked assistant mode requires Android 13") -> {
            "מצב עוזר כשהמסך נעול דורש אנדרואיד 13 ומעלה עם Shizuku."
        }

        raw.startsWith("Enable Voice assistant mode or Virtual display") -> {
            "הפעל 'עוזר קולי' או 'מסך ברקע' בהגדרות צנחן כדי להשתמש כשהמסך נעול."
        }

        raw.contains("The virtual display shares the phone") -> {
            "המסך הווירטואלי חולק את מצב הכיבוי של הטלפון. העיר את המסך ונסה שוב."
        }

        raw.startsWith("Freefall could not read the screen.") -> {
            "צנחן לא הצליח לקרוא את המסך. בדוק את שירות הנגישות או את Shizuku."
        }

        raw.startsWith("Unlock your phone and enable Allow use while locked") -> {
            "בטל את נעילת הטלפון או הפעל 'שימוש כשהמסך נעול' בהגדרות העוזר הקולי."
        }

        raw.startsWith("Sign in to ChatGPT") -> {
            "התחבר לחשבון ChatGPT לפני הפעלת צנחן."
        }

        raw.startsWith("Freefall stopped because you signed out") -> {
            "צנחן נעצר כי התנתקת מחשבון ChatGPT."
        }

        raw.startsWith("Voice assistant requires Android 13") -> {
            "מצב עוזר קולי במסך ברקע דורש אנדרואיד 13 ומעלה עם Shizuku."
        }

        raw.startsWith("Freefall stopped. OpenAI blocked an action.") -> {
            "צנחן נעצר: OpenAI חסמה פעולה."
        }

        raw.startsWith("Session ended after") -> {
            "הסשן הסתיים."
        }

        raw.startsWith("Skydive ended the session") -> {
            "Skydive סיים את הסשן."
        }

        raw == "Stopped Freefall." -> {
            "צנחן נעצר."
        }

        raw == "The Skydive connection timed out." -> {
            "הזמן הקצוב לחיבור ל-Skydive הסתיים."
        }

        raw == "Skydive disconnected." -> {
            "החיבור ל-Skydive נותק."
        }

        raw == "Skydive disconnected before reporting a result." -> {
            "החיבור ל-Skydive נותק לפני שהתקבלה תוצאה. בדוק את המסך לפני שתנסה שוב."
        }

        raw == "Skydive rejected the session during startup." -> {
            "Skydive דחה את הסשן בזמן ההפעלה. נסה שוב."
        }

        raw == "Skydive closed the session during startup." -> {
            "Skydive סגר את הסשן בזמן ההפעלה. נסה שוב."
        }

        raw.startsWith("Skydive closed the session") && raw.contains(" after ") -> {
            "Skydive סגר את הסשן."
        }

        raw.startsWith("Skydive closed the session") -> {
            "Skydive סגר את הסשן בגלל שגיאה${protocolCode(raw)}."
        }

        raw.startsWith("Skydive reported a session error") -> {
            "Skydive דיווח על שגיאה בסשן${protocolCode(raw)}."
        }

        raw == "Skydive sent an invalid command batch." ||
            raw == "Skydive sent a command without an ID." ||
            raw == "Skydive sent a command without a body." -> {
            "Skydive שלח פקודה שצנחן לא הצליח לפענח, ולכן הסשן נעצר."
        }

        raw.startsWith("Skydive sent ") && raw.endsWith("inputs in a row that this phone cannot perform.") -> {
            "Skydive ביקש שוב ושוב פעולות שהטלפון הזה לא יכול לבצע, ולכן הסשן נעצר."
        }

        raw == "The Skydive message exceeded its 64 KiB protocol limit." -> {
            "הודעה ל-Skydive חרגה ממגבלת הגודל של הפרוטוקול (64KiB), ולכן הסשן נעצר."
        }

        raw == "The network changed before signaling." -> {
            "הרשת השתנתה לפני ההתחברות ל-Skydive. נסה שוב."
        }

        raw == "The Skydive screen connection failed. Check the network and screen control setup." -> {
            "חיבור המסך ל-Skydive נכשל. בדוק את הרשת ואת הגדרות השליטה במסך."
        }

        raw == "Android could not create the Skydive WebRTC connection." -> {
            "אנדרואיד לא הצליח ליצור את חיבור ה-WebRTC ל-Skydive."
        }

        raw == "Freefall needs an H.264 screen encoder. WebRTC found none on this phone." -> {
            "צנחן צריך מקודד מסך H.264, ו-WebRTC לא מצא כזה בטלפון הזה."
        }

        raw == "WebRTC did not produce a screen offer." -> {
            "WebRTC לא הכין את שיתוף המסך. נסה שוב."
        }

        raw == "Freefall stopped receiving screen frames." -> {
            "צנחן הפסיק לקבל תמונות מסך."
        }

        raw == "Freefall lost the result of a phone input. Check the screen before retrying." -> {
            "צנחן איבד את תוצאת הפעולה בטלפון. בדוק את המסך לפני שתנסה שוב."
        }

        raw.endsWith(" timed out. Check the connection and try again.") -> {
            "${startupStageHebrew(raw.removeSuffix(" timed out. Check the connection and try again."))}: " +
                "הזמן הקצוב הסתיים. בדוק את החיבור ונסה שוב."
        }

        else -> {
            raw
        }
    }

/** The protocol code in "(...)", which Skydive reports without account details. */
private fun protocolCode(raw: String): String =
    raw
        .substringAfter('(', "")
        .substringBefore(')', "")
        .takeIf { it.isNotBlank() }
        ?.let { " ($it)" }
        .orEmpty()

private fun startupStageHebrew(stage: String): String =
    when (stage) {
        "Starting Freefall" -> "הפעלת צנחן"
        "Starting the background service" -> "הפעלת שירות הרקע"
        "Waiting for the network" -> "המתנה לרשת"
        "Preparing WebRTC" -> "הכנת WebRTC"
        "Connecting to Skydive" -> "התחברות ל-Skydive"
        "Opening the secure connection" -> "פתיחת החיבור המאובטח"
        else -> stage
    }

internal fun usageWindowLabelHebrew(kind: SkydiveUsageWindow.Kind): String =
    when (kind) {
        SkydiveUsageWindow.Kind.TRIAL -> "תקופת ניסיון"
        SkydiveUsageWindow.Kind.FIVE_HOURS -> "5 שעות"
        SkydiveUsageWindow.Kind.WEEKLY -> "שבועי"
        SkydiveUsageWindow.Kind.PRIMARY -> "חלון ראשי"
        SkydiveUsageWindow.Kind.SECONDARY -> "חלון משני"
    }

/** For example "שבועי: 73% נוצלו · מתאפס בעוד יומיים". The reset is shown only when the server reports it. */
internal fun usageWindowHebrew(
    window: SkydiveUsageWindow,
    nowMillis: Long,
): String =
    listOfNotNull(
        "${usageWindowLabelHebrew(window.kind)}: ${window.usedPercent}% נוצלו",
        window.resetAtSeconds?.let { resetInHebrew(it * 1000 - nowMillis) },
    ).joinToString(" · ")

/** Rounds up, so a reset is never promised earlier than the server reported. */
internal fun resetInHebrew(remainingMillis: Long): String {
    if (remainingMillis <= 0) return "מתאפס בקרוב"
    val minutes = ceilDiv(remainingMillis, 60_000L)
    val hours = ceilDiv(minutes, 60L)
    val days = ceilDiv(hours, 24L)
    val amount =
        when {
            minutes < 60 -> hebrewCount(minutes, "דקה", "2 דקות", "דקות")
            hours < 48 -> hebrewCount(hours, "שעה", "שעתיים", "שעות")
            else -> hebrewCount(days, "יום", "יומיים", "ימים")
        }
    return "מתאפס בעוד $amount"
}

private fun ceilDiv(
    value: Long,
    unit: Long,
): Long = (value + unit - 1) / unit

private fun hebrewCount(
    count: Long,
    one: String,
    two: String,
    many: String,
): String =
    when (count) {
        1L -> one
        2L -> two
        else -> "$count $many"
    }

/** Shown only from what the server reported, never a guessed cause. */
internal fun usageWarningHebrew(usage: SkydiveUsage): String? =
    when {
        usage.exhausted -> "הגעת למגבלת השימוש ב-Skydive."
        usage.nearLimit -> "השימוש ב-Skydive קרוב למגבלה."
        else -> null
    }

internal fun usageFailureHebrew(failure: SkydiveUsageFailure): String =
    when (failure) {
        SkydiveUsageFailure.SIGN_IN -> "השרת לא אישר את החשבון לבדיקת השימוש. אם זה חוזר, התנתק והתחבר מחדש."
        SkydiveUsageFailure.RATE_LIMITED -> "השרת מגביל כרגע בקשות. נסה שוב מאוחר יותר."
        SkydiveUsageFailure.NETWORK -> "לא ניתן להגיע לשרת. בדוק את החיבור לאינטרנט ונסה שוב."
        SkydiveUsageFailure.REQUEST -> "בדיקת השימוש נכשלה. נסה שוב מאוחר יותר."
        SkydiveUsageFailure.NOT_REPORTED -> "החשבון לא דיווח על נתוני שימוש ב-Skydive."
    }
