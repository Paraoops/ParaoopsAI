# Paraoops Ai (Android)

Create short vertical videos (up to 60 s, 1080p or 2K):
- animated video from a script (each scene drawn, then animated into a short clip)
- AI scene images in 2D mythical, 3D toddler or cinematic style, with recurring characters
- your own images, cinematic motion, narration (typed, recorded, or your cloned voice), your own music
- the whole project is saved: reopen the app and continue the same story
- share to YouTube, TikTok, Facebook or Instagram

## Run the app
Open this folder in Android Studio (Ladybug or newer), let Gradle sync, run on a device/emulator.

## Run the backend (needed for AI images and the cloned voice)
Node 18+.
    cd backend
    npm install
    APP_TOKEN=a-long-random-secret \
    OPENAI_API_KEY=your_openai_key \
    GEMINI_API_KEY=your_google_ai_key \
    ELEVENLABS_API_KEY=your_elevenlabs_key \
    npm start
Set the same secret as CloudConfig.APP_TOKEN in VoiceCloneClient.kt. The emulator reaches your computer at
http://10.0.2.2:3000. For a real phone/production deploy the backend over https, put that URL in
CloudConfig.BACKEND_URL and delete android:usesCleartextTraffic from the manifest.
All three keys are optional: without one, only the matching feature is unavailable
(OPENAI = AI scene images, ELEVENLABS = cloned voice, GEMINI = animated clips from a script).
Image model: set IMAGE_MODEL to change it (default gpt-image-1.5).
Animation model: set VIDEO_MODEL to change it (default veo-3.1-fast-generate-preview).
