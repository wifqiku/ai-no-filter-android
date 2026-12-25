# AI No Filter Android

A free-first Android AI chat app starter. The app uses one OpenRouter-compatible chat endpoint, supports streaming replies, and does not silently switch to paid providers.

## Build APK
GitHub Actions builds a debug APK on every push to `main`. Open **Actions → Android APK Build**, then download the `ai-no-filter-debug-apk` artifact.

## First launch
1. Install the APK.
2. Open Settings in the app.
3. Add your own API key and model ID.
4. Save and start chatting.

The app does not include an API key. Provider/model availability and free-tier quotas are controlled by the provider. Never share your API key.

## Scope
This is an initial installable MVP. It includes a chat screen, streaming response display, and settings for a single OpenRouter-compatible endpoint. More features such as persistent conversation history, image/file input, voice, and image generation are not included yet.
