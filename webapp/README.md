# VeggieVoice AI Web App

Self-contained React + Vite + TypeScript frontend for VeggieVoice AI, connected to the FastAPI + Gemini backend on Render.

## Local Development

```bash
npm install
cp .env.example .env
npm run dev
```

## Production Build

```bash
npm run build
```

## Environment Variables

- `VITE_API_BASE_URL`: Backend URL (default: `https://veggievoice-api.onrender.com`)
