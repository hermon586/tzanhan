# צנחן (Tzanhan)

עוזר AI קולי ומסכי בעברית ל־Android (`io.github.hermon586.tzanhan`, ארכיטקטורת `arm64-v8a`), מבוסס על ChatGPT / Skydive.

## עיקרי הפיצ'רים
- **ממשק מלא בעברית (RTL)** בעיצוב jade/forest נקי ונוח, כולל שכבת ציור, בועה צפה, והגדרות תלויות־הקשר.
- **שליטה מובנית במסך (Accessibility Service)** — עובד מיד מאנדרואיד 11+ בלי צורך ב־Shizuku או באפליקציות חיצוניות (כולל מדריך מובנה ל"הגדרות מוגבלות" באנדרואיד 13+).
- **מצב מתקדם עם Shizuku** — מסך וירטואלי פרטי ברקע (Android 13+), מעבר דינמי בין המסך הראשי לרקע בקול או בלחיצה, ומהירות גבוהה יותר.
- **קיצורי `@ff` נייטיביים:** פתיחת אפליקציות בעברית, שליחת ווצאפ וחיוג לפי איש קשר (עם זיהוי כפילויות לפי `CONTACT_ID`), ניווט ב־Waze/Maps, טיימר, שעון מעורר, פנס ועוצמת שמע.
- **מצב רכב (Android Auto / Bluetooth):** הקראת תשובות בעברית ב־TTS בערוץ הניווט כדי שלא יושתק ע״י מערכת הרכב.
- **זיכרון מקומי והוראות אישיות:** שמורים מקומית במכשיר, מוחרגים מגיבוי Google ו־Device Transfer, ונמחקים אוטומטית בהתנתקות.
- **בדיקת עדכונים מובנית:** בדיקה קלילה פעם ביום מול GitHub Releases.

## הערות טכניות
- **ABI:** חבילות ה־Debug וה־Release נבנות ל־`arm64-v8a` בלבד (כל טלפון אנדרואיד מודרני 64-bit; אמולטורי `x86_64` ומכשירי 32-bit אינם נתמכים).
- **לינטר מהיר (`ktrs`):** משימות `ktlintCheck` ו־`ktlintFormat` משתמשות ב־[`ktrs`](https://github.com/Hexay/ktrs/releases) (בינארי Rust נייטיבי, ~150ms) ב־`~/.local/bin/ktrs` או ב־`PATH`.

## בנייה ובדיקות
```sh
# בדיקה מהירה (ktrs Rust linter + בדיקות יחידה):
./gradlew fastCheck

# בדיקה מלאה (כולל Android Lint מחמיר):
./gradlew ktlintCheck lintDebug testDebugUnitTest

# בניית Release APK (חתום, R8 מופעל כברירת מחדל):
./gradlew assembleRelease
```

למדריך התקנה מפורט ראו [SETUP.md](SETUP.md).

## קרדיטים ורישיון
**צנחן (Tzanhan)** מבוסס על פרויקט הקוד הפתוח **[Freefall](https://github.com/colonelpanic8/freefall)** מאת **Ivan Malison**, ומופץ תחת אותו רישיון **MIT** — ראו [LICENSE](LICENSE) (כלול גם בתוך ה־APK ב־`assets/LICENSE.txt`).
