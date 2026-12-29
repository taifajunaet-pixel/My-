# Personal AI Agent (Android) — সার্ভার ও ডেটাবেস ছাড়া

সম্পূর্ণ জেনেরিক Android AI Agent (Kotlin + Jetpack Compose)। কোনো নির্দিষ্ট অ্যাপ হার্ডকোড করা নেই — এটি ভয়েস, Gemini/ChatGPT, স্ক্রিন কন্ট্রোল (`AccessibilityService`) ও দৈনিক টাস্ক শিডিউলার (`AlarmManager`) ব্যবহার করে যেকোনো কাজ পরিচালনা করতে পারে।

## APK ডাউনলোড করার ২টি উপায়

### উপায় ১: GitHub Actions (পিসি/Android Studio ছাড়াই ফোন থেকে)
1. [github.com](https://github.com)-এ একটি নতুন (Private বা Public) রিপোজিটরি তৈরি করুন।
2. এই `.zip` ফাইলটি আনজিপ করে ভেতরের সব ফাইল (`.github` ফোল্ডারসহ) সেই রিপোজিটরিতে আপলোড করুন।
3. রিপোজিটরির **Actions** ট্যাবে যান — `Build Android APK` অটোমেটিক চলবে (প্রায় ৩–৫ মিনিট লাগবে)।
4. শেষ হলে সবুজ টিক চিহ্নে ক্লিক করে **Artifacts → PersonalGeminiAgent-debug-apk** থেকে সরাসরি `.apk` ডাউনলোড করুন।

### উপায় ২: Android Studio (কম্পিউটারে)
1. `.zip` আনজিপ করে Android Studio-তে `PersonalGeminiAgent` ফোল্ডারটি খুলুন।
2. Gradle Sync শেষ হলে **Build → Build Bundle(s) / APK(s) → Build APK(s)** ক্লিক করুন।
3. তৈরি হওয়া `app-debug.apk` ফোনে কপি করে ইনস্টল করুন।

## ফোনে সেটআপ
1. অ্যাপ খুলে **Setup** ট্যাবে আপনার ফ্রি **Gemini API Key** (অথবা OpenAI API Key) দিন।
2. **১. Accessibility (স্ক্রিন কন্ট্রোল)** চালু করুন (`Personal AI Screen Controller`)।
3. **২. Display Over Other Apps** ও **৩. Battery Optimization বন্ধ** করুন।
