# Revisal

**[⬇️ للآيفون (Revisal-unsigned.ipa)](https://github.com/ibnkabed/revisal-app/releases/latest/download/Revisal-unsigned.ipa)** · **[⬇️ للأندرويد (Revisal.apk)](https://github.com/ibnkabed/revisal-app/releases/latest/download/Revisal.apk)** · [دليل الاستخدام](دليل-الاستخدام.md) · [كل الإصدارات](https://github.com/ibnkabed/revisal-app/releases)

تطبيق مجاني ومفتوح المصدر للآيفون والأندرويد يساعد الطالب على مراجعة ما ذاكره، في المواد الدراسية وفي اختبارات قياس (القدرات والتحصيلي)، بأسئلة «اختر الإجابة الصحيحة» من أربعة خيارات. وكل الحل على الجوال نفسه: لا طباعة ولا أوراق.

- **المنهج:** يضيف الطالب كتاب أي مادة أو ملخصًا لها بصيغة PDF، ويسمّي وحداته بصفحاتها، ويختار وحدة وعدد الأسئلة من 1 إلى 10. يكتب الذكاء الاصطناعي الأسئلة بمفتاح الطالب المجاني، موزعة على أقسام الوحدة ومهاراتها، وزر «حدّث» يأتي بأسئلة جديدة لم تُسأل من قبل.
- **التحصيلي** (الرياضيات والفيزياء والكيمياء والأحياء) **والقدرات** (اللفظي والكمي): بنك أسئلة داخل التطبيق، يعمل بلا إنترنت: 2004 أسئلة للتحصيلي (قرابة 500 لكل مادة)، و4007 أسئلة للقدرات (2002 لفظي و2005 كمي)، بمهارات متنوعة. لا يتكرر سؤال حتى يمر الطالب على البنك كله.
- **«اشرح لي»:** تحت كل سؤال، يكتب الذكاء الاصطناعي سبب الإجابة الصحيحة عند الطلب فقط، بمفتاح الطالب، ويُحفظ الشرح في الجوال.
- **النتيجة:** الدرجة، والدرجة حسب المهارة، وكل سؤال بإجابة الطالب والإجابة الصحيحة، وزر «أعد أخطائي».
- **الخصوصية:** كل البيانات في الجوال وحده، والمفاتيح محفوظة مشفّرة في الجوال (Keychain في الآيفون، وAndroid Keystore في الأندرويد)، والجوال يتصل بمزوّد الذكاء الاصطناعي مباشرة.

## مقطع توضيحي

[![شاهد المقطع التوضيحي لتطبيق Revisal](docs/video/thumbnail.jpg)](https://youtu.be/OfxgbbrDcUA)

**[شاهده على YouTube](https://youtu.be/OfxgbbrDcUA)**

## صور من التطبيق

| بنك القدرات | سؤال مقارنة | بعد الإجابة و«اشرح لي» |
| --- | --- | --- |
| <img src="docs/screenshots/bank.png" width="240"> | <img src="docs/screenshots/question.png" width="240"> | <img src="docs/screenshots/answered.png" width="240"> |

| النتيجة حسب المهارة | المنهج والملخصات | مزودو الذكاء الاصطناعي |
| --- | --- | --- |
| <img src="docs/screenshots/result.png" width="240"> | <img src="docs/screenshots/curricula.png" width="240"> | <img src="docs/screenshots/settings.png" width="240"> |

## الوضع الداكن

يتبع التطبيق مظهر الآيفون تلقائيًا، فإذا كان الجوال على الوضع الداكن ظهر به.

| سؤال | بعد الإجابة | البنك | النتيجة |
| --- | --- | --- | --- |
| <img src="docs/screenshots/dark/question.png" width="180"> | <img src="docs/screenshots/dark/answered.png" width="180"> | <img src="docs/screenshots/dark/bank.png" width="180"> | <img src="docs/screenshots/dark/result.png" width="180"> |

## التثبيت

نزّل أحدث `Revisal-unsigned.ipa` من صفحة [الإصدارات](https://github.com/ibnkabed/revisal-app/releases)، وثبّته بـ [Sideloadly](https://sideloadly.io/) وحساب Apple مجاني. والخطوات كاملة في [دليل الاستخدام](دليل-الاستخدام.md).

وفي الأندرويد: نزّل `Revisal.apk` من الصفحة نفسها وافتحه على الجوال، واسمح بالتثبيت من المتصفح أو مدير الملفات مرة واحدة.

## مزودو الذكاء الاصطناعي

للمنهج و«اشرح لي» فقط. يربط الطالب مفتاحًا مجانيًا واحدًا على الأقل من «الإعدادات»: Gemini (ويقرأ وحده صفحات PDF المصوّرة وأشكال الأسئلة)، أو Qwen وGroq وCerebras وMistral وOpenRouter، أو DeepSeek الرخيص. وإن رُبط مزوّدان راجع الثاني إجابات الأول.

## البناء

يُبنى التطبيق بلا Mac على GitHub Actions (`.github/workflows/build-ipa.yml`): يفحص قواعد المراجعة والبنكين، ثم يخرج `Revisal-unsigned.ipa`، وكل وسم `v*` يرفقه بإصدار.

ونسخة الأندرويد في مجلد [`android/`](android) بلغة Kotlin وJetpack Compose، بالقواعد والبنكين أنفسهم (مجلد `bank/` نفسه). ويبنيها `.github/workflows/android.yml` ويجرّبها في محاكي أندرويد: البنكان والمنهج ببديل عن مزوّد الذكاء الاصطناعي، و«اشرح لي» والنتيجة والإعدادات.

## المساهمة

الملاحظات والاقتراحات وتصحيح الأسئلة مرحب بها عبر [Issues](https://github.com/ibnkabed/revisal-app/issues)، والتفاصيل في [دليل المساهمة](CONTRIBUTING.md).

## الترخيص

الترخيص MIT: يسمح باستعمال التطبيق ونسخه وتعديله ونشره مجانًا، بشرط إبقاء سطر الحقوق في كل نسخة.

Copyright (c) 2026 IbnKabed
