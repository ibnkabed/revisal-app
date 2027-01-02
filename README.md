# Revisal

**تطبيق مجاني للطالب على الآيفون والأندرويد: يراجع دروسه ويستعد للقدرات والتحصيلي بأسئلة «اختر الإجابة الصحيحة».**

[![شاهد المقطع التوضيحي لتطبيق Revisal](docs/video/demo.gif)](https://youtu.be/hD-Tv-LuSQI)

**[شاهد المقطع كاملًا على YouTube](https://youtu.be/hD-Tv-LuSQI)**

<p align="center">
  <a href="https://appgallery.huawei.com/app/C120071567"><img src="https://img.shields.io/badge/Android-HUAWEI%20AppGallery-C7000B?style=for-the-badge&logo=huawei&logoColor=white" alt="التنزيل من HUAWEI AppGallery"></a>
  &nbsp;
  <a href="https://github.com/ibnkabed/revisal-app/releases/latest/download/Revisal.apk"><img src="https://img.shields.io/badge/Android-Revisal.apk-2e7d32?style=for-the-badge&logo=android&logoColor=white" alt="تنزيل Revisal.apk"></a>
  &nbsp;
  <a href="#التثبيت"><img src="https://img.shields.io/badge/iPhone-Downloadal-111111?style=for-the-badge&logo=apple&logoColor=white" alt="التثبيت على الآيفون"></a>
</p>

[دليل الاستخدام](دليل-الاستخدام.md) · [كل الإصدارات](https://github.com/ibnkabed/revisal-app/releases)

تطبيق مجاني ومفتوح المصدر للآيفون والأندرويد يساعد الطالب على مراجعة ما ذاكره، في المواد الدراسية وفي اختبارات قياس (القدرات والتحصيلي)، بأسئلة «اختر الإجابة الصحيحة» من أربعة خيارات. وكل الحل على الجوال نفسه: لا طباعة ولا أوراق.

- **المنهج:** يضيف الطالب كتاب أي مادة أو ملخصًا لها بصيغة PDF، ولو بلغ 300 ميجا فيُحفظ كاملًا، ويسمّي وحداته بصفحاتها، ويختار وحدة وعدد الأسئلة من 1 إلى 10. يكتب الذكاء الاصطناعي الأسئلة بمفتاح الطالب المجاني، موزعة على أقسام الوحدة ومهاراتها، وزر «حدّث» يأتي بأسئلة جديدة لم تُسأل من قبل.
- **التحصيلي** (الرياضيات والفيزياء والكيمياء والأحياء) **والقدرات** (اللفظي والكمي): بنك أسئلة داخل التطبيق، يعمل بلا إنترنت: 2004 أسئلة للتحصيلي (قرابة 500 لكل مادة)، و4007 أسئلة للقدرات (2002 لفظي و2005 كمي)، بمهارات متنوعة. لا يتكرر سؤال حتى يمر الطالب على البنك كله.
- **«اشرح لي»:** تحت كل سؤال، يكتب الذكاء الاصطناعي سبب الإجابة الصحيحة عند الطلب فقط، بمفتاح الطالب، ويُحفظ الشرح في الجوال. وإن أخطأ الطالب بدأ الشرح من اختياره: لماذا يبدو صحيحًا، وأين يخطئ.
- **«مهاراتي»:** نسبة كل مهارة من المراجعات المكتملة، من الأضعف، وعدد الأسئلة التي بُنيت عليها، والمهارات التي تحسّنت. يحسبها الجوال وحده بلا ذكاء اصطناعي ولا إنترنت.
- **«راجع مهاراتي الضعيفة»:** في البنكين أسئلة لم تمر على الطالب من مهاراته الضعيفة أولًا، وفي المنهج أسئلة جديدة تُكتب عليها.
- **النتيجة:** الدرجة، والدرجة حسب المهارة، وكل سؤال بإجابة الطالب والإجابة الصحيحة، وزر «أعد أخطائي».
- **الخصوصية:** كل البيانات في الجوال وحده، والمفاتيح محفوظة مشفّرة في الجوال (Keychain في الآيفون، وAndroid Keystore في الأندرويد)، والجوال يتصل بمزوّد الذكاء الاصطناعي مباشرة.

## صور من التطبيق

| بنك القدرات | سؤال مقارنة | بعد الإجابة و«اشرح لي» |
| --- | --- | --- |
| <img src="docs/screenshots/bank.png" width="240"> | <img src="docs/screenshots/question.png" width="240"> | <img src="docs/screenshots/answered.png" width="240"> |

| النتيجة حسب المهارة | مهاراتي | المنهج والملخصات | مزودو الذكاء الاصطناعي |
| --- | --- | --- | --- |
| <img src="docs/screenshots/result.png" width="180"> | <img src="docs/screenshots/skills.png" width="180"> | <img src="docs/screenshots/curricula.png" width="180"> | <img src="docs/screenshots/settings.png" width="180"> |

## الوضع الداكن

يتبع التطبيق مظهر الآيفون تلقائيًا، فإذا كان الجوال على الوضع الداكن ظهر به.

| سؤال | بعد الإجابة | البنك | النتيجة |
| --- | --- | --- | --- |
| <img src="docs/screenshots/dark/question.png" width="180"> | <img src="docs/screenshots/dark/answered.png" width="180"> | <img src="docs/screenshots/dark/bank.png" width="180"> | <img src="docs/screenshots/dark/result.png" width="180"> |

## التثبيت

التطبيق غير منشور في App Store بعد، فيُثبَّت على الآيفون من كمبيوتر Windows:

1. نزّل [Downloadal.exe](https://github.com/ibnkabed/revisal-app/releases/latest/download/Downloadal.exe)، وهو أداة مجانية **لتثبيت تطبيقات iOS من كمبيوتر Windows**. ويلزمه برنامج Apple Devices (أو iTunes) من متجر Microsoft. وإن حذّر Windows SmartScreen بأنه غير موقّع فاختر «مزيد من المعلومات» ثم «التشغيل على أي حال».
2. نزّل ملف [`Revisal-unsigned.ipa`](https://github.com/ibnkabed/revisal-app/releases/latest/download/Revisal-unsigned.ipa)، فيلتقطه Downloadal من مجلد التنزيلات وحده. ثم صِل الآيفون بالكابل وافتح قفله، واكتب في Downloadal بريد حساب Apple (يكفي الحساب المجاني)، واضغط «ثبّت» أمام Revisal. فيوقّعه Downloadal بحسابك ويثبّته.
3. في الآيفون أول مرة: فعّل «وضع المطوّر» من الإعدادات ← الخصوصية والأمان، ثم وثّق حسابك من الإعدادات ← عام ← VPN وإدارة الأجهزة.

بالحساب المجاني يعمل التطبيق المثبّت سبعة أيام، ويجدده Downloadal وحده كل 5 أيام (مدة تستطيع تغييرها من إعداداته) متى كان الآيفون على شبكة Wi-Fi نفسها (أو بالكابل)، وبياناتك لا تضيع. وكلمة المرور تذهب إلى Apple وحدها، ولا تُحفظ إلا في «مدير بيانات الاعتماد» في Windows إذا اخترت «احفظ». والشفرة المصدرية لـ Downloadal في [ibnkabed/downloadal-desktop](https://github.com/ibnkabed/downloadal-desktop).

وعلى Mac، أو بأداة تثبيت أخرى، يبقى ملف `Revisal-unsigned.ipa` في صفحة الإصدار.

والخطوات كاملة في [دليل الاستخدام](دليل-الاستخدام.md).

وفي الأندرويد: ثبّته مباشرة من متجر [HUAWEI AppGallery](https://appgallery.huawei.com/app/C120071567)، أو افتح المتجر واكتب في البحث: Revisal. ومن لا يستخدم AppGallery ينزّل `Revisal.apk` من الصفحة نفسها ويفتحه على الجوال، ويسمح بالتثبيت من المتصفح أو مدير الملفات مرة واحدة.

## مزودو الذكاء الاصطناعي

للمنهج و«اشرح لي» فقط. يربط الطالب مفتاحًا مجانيًا واحدًا على الأقل من «الإعدادات»: Gemini (ويقرأ وحده صفحات PDF المصوّرة وأشكال الأسئلة)، أو Qwen وGroq وCerebras وMistral وOpenRouter، أو DeepSeek الرخيص. وإن رُبط مزوّدان راجع الثاني إجابات الأول.

## البناء

يُبنى التطبيق بلا Mac على GitHub Actions (`.github/workflows/build-ipa.yml`): يفحص قواعد المراجعة والبنكين، ثم يخرج `Revisal-unsigned.ipa`، ويُرفق بالإصدار عند نشره.

ونسخة الأندرويد في مجلد [`android/`](android) بلغة Kotlin وJetpack Compose، بالقواعد والبنكين أنفسهم (مجلد `bank/` نفسه). ويبنيها `.github/workflows/android.yml` ويجرّبها في محاكي أندرويد: البنكان والمنهج ببديل عن مزوّد الذكاء الاصطناعي، و«اشرح لي» والنتيجة و«مهاراتي» والإعدادات.

## المساهمة

الملاحظات والاقتراحات وتصحيح الأسئلة مرحب بها عبر [Issues](https://github.com/ibnkabed/revisal-app/issues)، والتفاصيل في [دليل المساهمة](CONTRIBUTING.md).

## الدعم الفني

مشكلة أو سؤال؟ اكتب في [صفحة الدعم](https://ibnkabed-support.pages.dev/?app=revisal&lang=ar)، أو اختر «الدعم الفني» في الإعدادات.

## الترخيص

الترخيص MIT: يسمح باستعمال التطبيق ونسخه وتعديله ونشره مجانًا، بشرط إبقاء سطر الحقوق في كل نسخة.

ومجلد [`downloadal/`](downloadal) هو مصدر `Downloadal.exe`، أداة Windows المجانية المرفقة بإصدارات هذا المستودع، وله ترخيصه الخاص GPL-3.0-or-later ([downloadal/LICENSE](downloadal/LICENSE)).

Copyright (c) 2026 IbnKabed
