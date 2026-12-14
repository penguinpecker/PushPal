import { Container } from "@cloudflare/containers";

interface Env {
  LIQPULSE_CONTAINER: DurableObjectNamespace<LiqPulseContainer>;
  COINGECKO_API_KEY: string;
  COINGECKO_API_TIER: string;
}

export class LiqPulseContainer extends Container<Env> {
  defaultPort = 3001;
  sleepAfter = "15m";
  enableInternet = true;

  constructor(ctx: DurableObjectState, env: Env) {
    super(ctx, env);
    this.envVars = {
      PORT: "3001",
      NODE_ENV: "production",
      COINGECKO_API_TIER: env.COINGECKO_API_TIER || "demo",
      ...(env.COINGECKO_API_KEY ? { COINGECKO_API_KEY: env.COINGECKO_API_KEY } : {}),
    };
  }
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const id = env.LIQPULSE_CONTAINER.idFromName("primary");
    const container = env.LIQPULSE_CONTAINER.get(id);
    return container.fetch(request);
  },
};
