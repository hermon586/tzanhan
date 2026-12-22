package io.github.colonelpanic8.freefall.ui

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
            "צנחן נעצר — OpenAI חסמה פעולה."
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

        else -> {
            raw
        }
    }
