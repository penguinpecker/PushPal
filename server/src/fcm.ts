import crypto from "node:crypto";
import type { LiquidationAlertEvent } from "./types.js";

interface ServiceAccount {
  project_id: string;
  client_email: string;
  private_key: string;
}

let cachedAccessToken: { token: string; expiresAt: number } | null = null;

function parseServiceAccount(): ServiceAccount | null {
  const raw = process.env.FCM_SERVICE_ACCOUNT_JSON?.trim();
  if (!raw) return null;
  try {
    const parsed = JSON.parse(raw) as ServiceAccount;
    if (parsed.project_id && parsed.client_email && parsed.private_key) {
      return parsed;
    }
  } catch {
    return null;
  }
  return null;
}

function base64Url(input: string | Buffer): string {
  return Buffer.from(input)
    .toString("base64")
    .replace(/=/g, "")
    .replace(/\+/g, "-")
    .replace(/\//g, "_");
}

async function getGoogleAccessToken(sa: ServiceAccount): Promise<string> {
  if (cachedAccessToken && cachedAccessToken.expiresAt > Date.now() + 60_000) {
    return cachedAccessToken.token;
  }

  const now = Math.floor(Date.now() / 1000);
  const header = base64Url(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const payload = base64Url(
    JSON.stringify({
      iss: sa.client_email,
      scope: "https://www.googleapis.com/auth/firebase.messaging",
      aud: "https://oauth2.googleapis.com/token",
      iat: now,
      exp: now + 3600,
    })
  );

  const signer = crypto.createSign("RSA-SHA256");
  signer.update(`${header}.${payload}`);
  const signature = base64Url(signer.sign(sa.private_key));
  const assertion = `${header}.${payload}.${signature}`;

  const res = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion,
    }),
  });

  if (!res.ok) {
    throw new Error(`Google OAuth token exchange failed: ${res.status}`);
  }
  const data = (await res.json()) as { access_token: string; expires_in: number };
  cachedAccessToken = {
    token: data.access_token,
    expiresAt: Date.now() + (data.expires_in || 3500) * 1000,
  };
  return data.access_token;
}

export function isFcmConfigured(): boolean {
  return parseServiceAccount() !== null;
}

/**
 * Sends a high-priority Android notification via Google Cloud FCM HTTP v1 API.
 * Gracefully no-ops when FCM_SERVICE_ACCOUNT_JSON is not configured (SSE push handles live delivery).
 */
export async function sendFcmAlert(
  deviceToken: string,
  alert: LiquidationAlertEvent
): Promise<{ sent: boolean; reason?: string }> {
  const sa = parseServiceAccount();
  if (!sa) {
    return {
      sent: false,
      reason: "FCM_SERVICE_ACCOUNT_JSON not set (using built-in SSE push channel)",
    };
  }

  const accessToken = await getGoogleAccessToken(sa);
  const url = `https://fcm.googleapis.com/v1/projects/${sa.project_id}/messages:send`;

  const res = await fetch(url, {
    method: "POST",
    headers: {
      Authorization: `Bearer ${accessToken}`,
      "Content-Type": "application/json",
    },
    body: JSON.stringify({
      message: {
        token: deviceToken,
        android: {
          priority: "HIGH",
          notification: {
            channel_id: "liqpulse_critical_alerts",
            title: alert.title,
            body: alert.body,
            color: alert.severity === "CRITICAL" ? "#F43F5E" : "#F59E0B",
          },
        },
        data: {
          alertId: alert.alertId,
          wallet: alert.wallet,
          positionId: alert.positionId,
          severity: alert.severity,
          progressScore: String(alert.progressScore),
          distanceToLiqPct: String(alert.distanceToLiqPct),
          rescueUrl: alert.rescueUrl,
        },
      },
    }),
  });

  if (!res.ok) {
    const errText = await res.text().catch(() => "");
    return { sent: false, reason: `FCM ${res.status}: ${errText.slice(0, 120)}` };
  }
  return { sent: true };
}
