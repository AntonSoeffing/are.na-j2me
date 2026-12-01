// POST a WAV file, get back what Whisper makes of it. For this PC only.

const MODEL = '@cf/openai/whisper-large-v3-turbo';

export default {
    async fetch(request, env) {
        if (request.method !== 'POST') {
            return new Response('POST a recording', { status: 405 });
        }
        const input = {
            audio: { body: request.body, contentType: 'audio/wav' },
            vad_filter: true,
        };
        const asked = new URL(request.url).searchParams;
        if (asked.get('language')) {
            input.language = asked.get('language');
        }
        // Words that are likely to occur, so that they are spelled right.
        if (asked.get('hint')) {
            input.initial_prompt = asked.get('hint');
        }
        // Any further settings of the model, as JSON.
        if (asked.get('options')) {
            Object.assign(input, JSON.parse(asked.get('options')));
        }
        try {
            return Response.json({ ok: true, result: await env.AI.run(MODEL, input) });
        } catch (error) {
            return Response.json({ ok: false, error: String(error.message || error) });
        }
    },
};
