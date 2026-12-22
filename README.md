# צנחן (Tzanhan)

עוזר AI קולי ומסכי בעברית ל־Android (מבוסס על ChatGPT / Skydive), עם שליטה מובנית במסך, קיצורי דרך חכמים לווצאפ, שיחות וניווט, תמיכה במצב רכב (Android Auto / Bluetooth), וזיכרון מקומי פרטי.

## עיקרי הפיצ'רים
- **ממשק מלא בעברית (RTL)** בעיצוב jade/forest נקי ונוח, כולל שכבת ציור ובועה צפה.
- **שליטה מובנית במסך (Accessibility Service)** — עובד מיד מאנדרואיד 11+ בלי צורך ב־Shizuku או באפליקציות חיצוניות.
- **מצב טורבו עם Shizuku** — תומך גם ב־Shizuku למסך וירטואלי פרטי ברקע, מעבר דינמי בין המסך הראשי לרקע בקול או בלחיצה, ומהירות גבוהה יותר.
- **קיצורי `@ff` נייטיביים:** פתיחת אפליקציות בעברית, שליחת ווצאפ וחיוג לפי איש קשר (עם זיהוי כפילויות לפי `CONTACT_ID`), ניווט ב־Waze/Maps, טיימר, שעון מעורר, פנס ועוצמת שמע.
- **מצב רכב (Android Auto / Bluetooth):** הקראת תשובות בעברית ב־TTS בערוץ הניווט כדי שלא יושתק ע״י מערכת הרכב.
- **זיכרון מקומי והוראות אישיות:** שמורים מקומית במכשיר, מוחרגים מגיבוי Google, ונמחקים אוטומטית בהתנתקות.

## בנייה ובדיקות
```sh
# בדיקה מהירה (ktrs Rust linter + בדיקות יחידה):
./gradlew fastCheck

# בדיקה מלאה (כולל Android Lint מחמיר):
./gradlew ktlintCheck lintDebug testDebugUnitTest

# בניית APK:
./gradlew assembleDebug
./gradlew assembleRelease
```

לפירמוט מהיר (`ktrs` נייטיבי ב־Rust):
```sh
./gradlew ktlintFormat
```

## קרדיטים ורישיון
**צנחן (Tzanhan)** מבוסס על פרויקט הקוד הפתוח **[Freefall](https://github.com/colonelpanic8/freefall)** מאת **Ivan Malison**, ומופץ תחת אותו רישיון **MIT** — ראו [LICENSE](LICENSE).
