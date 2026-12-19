"""Google Gemini REST API client for SahamBot Backend Proxy.

Calls Google's Generative Language REST API directly via a shared httpx.Client:
`https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent`
with `x-goog-api-key` authentication and automatic 404/429/503 model fallback.
"""

from __future__ import annotations

import logging
import os
import time
from typing import Any, Callable, Dict, List, Optional

import httpx

logger = logging.getLogger("sahambot.gemini")

GEMINI_API_BASE = "https://generativelanguage.googleapis.com/v1beta/models"
DEFAULT_GEMINI_MODEL = "gemini-3.8-flash"
FALLBACK_GEMINI_MODEL = "gemini-3.5-flash-lite"
DEFAULT_MAX_OUTPUT_TOKENS = 2048
UNCONFIGURED_GEMINI_MESSAGE = "GEMINI_API_KEY belum diisi di environment server"
_FALLBACK_STATUS_CODES = (404, 429, 503, 504)
_TRANSIENT_RETRY_STATUS_CODES = (429, 503, 504)


class GeminiNotConfiguredError(RuntimeError):
    """Raised when GEMINI_API_KEY is not configured on the server."""


class GeminiApiError(RuntimeError):
    """Raised when the upstream Gemini REST API returns an error or invalid payload."""

    def __init__(self, message: str, status_code: Optional[int] = None) -> None:
        super().__init__(message)
        self.status_code = status_code


class GeminiRestClient:
    """Thin, testable REST client for Google Gemini `generateContent`."""

    def __init__(
        self,
        api_key: Optional[str] = None,
        model: Optional[str] = None,
        fallback_model: Optional[str] = None,
        http_client: Optional[httpx.Client] = None,
        timeout: float = 45.0,
        max_output_tokens: Optional[int] = None,
        max_retries_per_model: int = 2,
        retry_base_delay_sec: float = 0.8,
        sleeper: Callable[[float], None] = time.sleep,
    ) -> None:
        self._api_key = api_key
        self._model = model
        self._fallback_model = fallback_model
        self._timeout = float(timeout)
        self._max_output_tokens = max_output_tokens
        self._max_retries_per_model = max(1, int(max_retries_per_model))
        self._retry_base_delay_sec = max(0.0, float(retry_base_delay_sec))
        self._sleeper = sleeper
        if http_client is not None:
            self._http_client = http_client
            self._owns_client = False
        else:
            self._http_client = httpx.Client(trust_env=False, timeout=self._timeout)
            self._owns_client = True

    def close(self) -> None:
        """Close the internally managed httpx.Client connection pool."""
        if self._owns_client:
            self._http_client.close()

    def _resolve_api_key(self) -> str:
        if self._api_key is not None:
            return self._api_key.strip()
        return os.getenv("GEMINI_API_KEY", "").strip()

    def _resolve_max_output_tokens(self) -> int:
        if self._max_output_tokens is not None and self._max_output_tokens > 0:
            return int(self._max_output_tokens)
        raw = os.getenv("AI_MAX_OUTPUT_TOKENS", str(DEFAULT_MAX_OUTPUT_TOKENS)).strip()
        try:
            val = int(raw)
            return val if val > 0 else DEFAULT_MAX_OUTPUT_TOKENS
        except ValueError:
            return DEFAULT_MAX_OUTPUT_TOKENS

    @property
    def model(self) -> str:
        if self._model is not None and self._model.strip():
            return self._model.strip()
        return os.getenv("GEMINI_MODEL", DEFAULT_GEMINI_MODEL).strip() or DEFAULT_GEMINI_MODEL

    @property
    def fallback_model(self) -> str:
        if self._fallback_model is not None and self._fallback_model.strip():
            return self._fallback_model.strip()
        return (
            os.getenv("FALLBACK_GEMINI_MODEL", FALLBACK_GEMINI_MODEL).strip()
            or FALLBACK_GEMINI_MODEL
        )

    def is_configured(self) -> bool:
        return bool(self._resolve_api_key())

    def _build_url(self, model_name: str) -> str:
        return f"{GEMINI_API_BASE}/{model_name}:generateContent"

    @staticmethod
    def _extract_text(data: Dict[str, Any]) -> str:
        candidates = data.get("candidates") or []
        if not candidates:
            prompt_feedback = data.get("promptFeedback") or {}
            block_reason = prompt_feedback.get("blockReason")
            if block_reason:
                raise GeminiApiError(f"Gemini memblokir respons ({block_reason})")
            raise GeminiApiError("Gemini tidak mengembalikan kandidat respons")

        first = candidates[0] or {}
        content = first.get("content") or {}
        parts = content.get("parts") or []
        texts = [
            str(part.get("text"))
            for part in parts
            if isinstance(part, dict) and part.get("text") is not None
        ]
        combined = "".join(texts).strip()
        if not combined:
            finish_reason = first.get("finishReason") or "EMPTY"
            raise GeminiApiError(f"Respons teks Gemini kosong (finishReason={finish_reason})")
        return combined

    def _retry_sleep_delay(self, attempt: int, retry_after_header: Optional[str] = None) -> float:
        if retry_after_header:
            try:
                ra = float(retry_after_header.strip())
                if ra > 0:
                    return min(4.0, ra)
            except ValueError:
                pass
        return min(4.0, self._retry_base_delay_sec * (2**attempt))

    def _post_generate_content(self, payload: Dict[str, Any]) -> tuple[str, str]:
        api_key = self._resolve_api_key()
        if not api_key:
            raise GeminiNotConfiguredError(UNCONFIGURED_GEMINI_MESSAGE)

        primary = self.model
        fallback = self.fallback_model
        models_to_try: List[str] = [primary]
        if fallback and fallback != primary:
            models_to_try.append(fallback)

        headers = {
            "x-goog-api-key": api_key,
            "Content-Type": "application/json",
        }

        client = self._http_client
        last_error: Optional[GeminiApiError] = None
        for round_idx in range(self._max_retries_per_model):
            has_next_round = round_idx + 1 < self._max_retries_per_model
            saw_transient = False
            retry_after_hint: Optional[str] = None
            for idx, model_name in enumerate(models_to_try):
                url = self._build_url(model_name)
                has_next_model = idx + 1 < len(models_to_try)
                try:
                    resp = client.post(url, headers=headers, json=payload, timeout=self._timeout)
                except httpx.HTTPError as exc:
                    saw_transient = True
                    last_error = GeminiApiError(f"Kesalahan jaringan ke Gemini API: {exc}")
                    if has_next_model:
                        logger.warning(
                            "Gemini model '%s' network error (%s); falling back to '%s'",
                            model_name,
                            exc,
                            models_to_try[idx + 1],
                        )
                        continue
                    if has_next_round:
                        break
                    raise last_error from exc

                if resp.status_code in _TRANSIENT_RETRY_STATUS_CODES:
                    saw_transient = True
                    retry_after_hint = resp.headers.get("Retry-After") or retry_after_hint
                    detail = resp.text[:300]
                    try:
                        err_json = resp.json()
                        err_msg = (err_json.get("error") or {}).get("message")
                        if err_msg:
                            detail = str(err_msg)
                    except Exception:
                        pass
                    last_error = GeminiApiError(
                        f"Gemini API HTTP {resp.status_code}: {detail}",
                        status_code=resp.status_code,
                    )
                    if has_next_model:
                        logger.warning(
                            "Gemini model '%s' returned %d; falling back to '%s'",
                            model_name,
                            resp.status_code,
                            models_to_try[idx + 1],
                        )
                        continue
                    if has_next_round:
                        break
                    raise last_error

                if resp.status_code in _FALLBACK_STATUS_CODES and has_next_model:
                    logger.warning(
                        "Gemini model '%s' returned %d; falling back to '%s'",
                        model_name,
                        resp.status_code,
                        models_to_try[idx + 1],
                    )
                    last_error = GeminiApiError(
                        f"Model Gemini '{model_name}' gagal (HTTP {resp.status_code})",
                        status_code=resp.status_code,
                    )
                    continue

                if resp.status_code >= 400:
                    detail = resp.text[:300]
                    try:
                        err_json = resp.json()
                        err_msg = (err_json.get("error") or {}).get("message")
                        if err_msg:
                            detail = str(err_msg)
                    except Exception:
                        pass
                    raise GeminiApiError(
                        f"Gemini API HTTP {resp.status_code}: {detail}",
                        status_code=resp.status_code,
                    )

                try:
                    body = resp.json()
                except ValueError as exc:
                    raise GeminiApiError(f"Respons JSON Gemini tidak valid: {exc}") from exc

                text = self._extract_text(body)
                return text, model_name

            if saw_transient and has_next_round:
                delay = self._retry_sleep_delay(round_idx, retry_after_hint)
                logger.warning(
                    "All Gemini models returned transient error on round %d/%d; retrying in %.2fs",
                    round_idx + 1,
                    self._max_retries_per_model,
                    delay,
                )
                if delay > 0:
                    self._sleeper(delay)
                continue
            break

        if last_error is not None:
            raise last_error
        raise GeminiApiError("Gagal memanggil Gemini API")

    def generate(
        self,
        system_prompt: str,
        user_prompt: str,
        expect_json: bool = True,
        temperature: float = 0.25,
    ) -> Dict[str, str]:
        """Single-shot generation (JSON or plain text) via Gemini REST API."""
        generation_config: Dict[str, Any] = {
            "temperature": float(temperature),
            "maxOutputTokens": self._resolve_max_output_tokens(),
        }
        if expect_json:
            generation_config["responseMimeType"] = "application/json"

        payload: Dict[str, Any] = {
            "contents": [
                {
                    "role": "user",
                    "parts": [{"text": user_prompt}],
                }
            ],
            "generationConfig": generation_config,
        }
        if system_prompt and system_prompt.strip():
            payload["systemInstruction"] = {
                "parts": [{"text": system_prompt.strip()}]
            }

        text, used_model = self._post_generate_content(payload)
        return {"text": text, "model": used_model}

    def chat(
        self,
        system_prompt: str,
        history: List[Dict[str, str]],
        message: str,
        temperature: float = 0.35,
    ) -> Dict[str, str]:
        """Multi-turn chat via Gemini REST API with strict turn-alternation normalization."""
        raw_turns: List[tuple[str, str]] = []
        for turn in history or []:
            if isinstance(turn, dict):
                raw_role = str(turn.get("role", "user")).strip().lower()
                raw_text = str(turn.get("text", "")).strip()
            else:
                raw_role = str(getattr(turn, "role", "user")).strip().lower()
                raw_text = str(getattr(turn, "text", "")).strip()
            if not raw_text:
                continue
            gemini_role = "model" if raw_role in ("model", "assistant") else "user"
            raw_turns.append((gemini_role, raw_text))

        msg_text = str(message).strip() if message is not None else ""
        if msg_text:
            raw_turns.append(("user", msg_text))

        # Gemini REST API requires conversations to start with a "user" turn
        while raw_turns and raw_turns[0][0] != "user":
            raw_turns.pop(0)

        # Merge consecutive same-role turns so roles strictly alternate user/model
        merged_turns: List[tuple[str, str]] = []
        for role, text in raw_turns:
            if merged_turns and merged_turns[-1][0] == role:
                prev_role, prev_text = merged_turns[-1]
                merged_turns[-1] = (prev_role, f"{prev_text}\n\n{text}")
            else:
                merged_turns.append((role, text))

        contents: List[Dict[str, Any]] = [
            {"role": role, "parts": [{"text": text}]}
            for role, text in merged_turns
        ]

        payload: Dict[str, Any] = {
            "contents": contents,
            "generationConfig": {
                "temperature": float(temperature),
                "maxOutputTokens": self._resolve_max_output_tokens(),
            },
        }
        if system_prompt and system_prompt.strip():
            payload["systemInstruction"] = {
                "parts": [{"text": system_prompt.strip()}]
            }

        reply, used_model = self._post_generate_content(payload)
        return {"reply": reply, "model": used_model}
