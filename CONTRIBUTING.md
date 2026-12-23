# תרומה לצנחן

ברוכים הבאים! שיפורי עברית ונגישות, תיעוד, דיווחי תקלות ותיקוני קוד יתקבלו בברכה.

1. חפשו [דיווח קיים](https://github.com/hermon586/tzanhan/issues) לפני פתיחת דיווח חדש. לשינוי גדול כדאי לתאר קודם את השימוש הרצוי. לדיווח רגיש פעלו לפי [מדיניות האבטחה](SECURITY.md).
2. צרו ענף ממוקד מתוך `main`. קוד האפליקציה נמצא ב־[תיקיית Kotlin](app/src/main/java/io/github/colonelpanic8/freefall) ובדיקות היחידה ב־[תיקיית הבדיקות](app/src/test/java/io/github/colonelpanic8/freefall). מרחב השמות ההיסטורי נשמר. מזהה ההתקנה של צנחן הוא `io.github.hermon586.tzanhan`.
3. שמרו על ממשק עברי מימין לשמאל. הוסיפו בדיקת רגרסיה לתיקון ועדכנו את מדריך השימוש כשמשתנה התנהגות. בדיקות היחידה צריכות לרוץ ללא רשת, מכשיר או חשבון.

## סביבת בנייה ובדיקות

התקינו JDK 17, Android SDK Platform 37.1 ו־Build Tools 37.0.0. הגדירו `JAVA_HOME` ו־`ANDROID_HOME` בהתאם. התקינו [ktrs v0.5.3](https://github.com/Hexay/ktrs/releases/tag/v0.5.3) ב־`~/.local/bin/ktrs` או ב־`PATH`. משימות העיצוב משתמשות ב־ktrs. דוגמה להתקנה מאומתת בלינוקס נמצאת ב[תהליך ה־CI](.github/workflows/ci.yml).

הריצו משורש המאגר. ההפעלה הראשונה של Gradle עשויה להוריד תלויות.

```sh
./gradlew fastCheck
./gradlew ktlintCheck lintDebug testDebugUnitTest
./gradlew assembleDebug
./gradlew --stop
```

`fastCheck` מריץ בדיקת סגנון ובדיקות יחידה. לתיקוני עיצוב אוטומטיים הריצו `./gradlew ktlintFormat` ובדקו את ההבדלים. בניית Debug אינה דורשת סודות חתימה. הקובץ ייווצר ב־`app/build/outputs/apk/debug/app-debug.apk` למכשיר `arm64-v8a` עם סיומת חבילה `.debug`.

## לפני פתיחת Pull Request

- תארו את הבעיה, השינוי והבדיקות שביצעתם. לשינוי ממשק ציינו גרסת Android ומסלול שליטה שנבדקו. צירוף צילום מתאים רק עם נתוני דמה.
- בדקו שאין בשינוי קובצי חתימה, אסימונים, לוגים, הקלטות או פרטי משתמש. שמרו על הקרדיטים בשני עותקי הרישיון.
- התרומות מופצות ברישיון [MIT](LICENSE) של צנחן המבוסס על [Freefall](https://github.com/colonelpanic8/freefall) מאת Ivan Malison.

[בדיקות מכשיר והפצה](docs/RELEASE.md)
