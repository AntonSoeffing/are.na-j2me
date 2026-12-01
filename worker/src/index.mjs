// The Worker: it runs on a timer and has no address to be called at.
import { run } from './transcribe.mjs';

export default {
    async scheduled(controller, env) {
        await run(env, { fetch: (url, options) => fetch(url, options), log: console.log });
    },
};
