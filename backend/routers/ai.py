"""Gemini AI proxy endpoints (/api/ai/generate, /api/ai/chat)."""

from __future__ import annotations

import logging
from typing import Callable

from fastapi import APIRouter, Depends, HTTPException, status

from gemini_ai import (
    GeminiApiError,
    GeminiNotConfiguredError,
    GeminiRestClient,
    UNCONFIGURED_GEMINI_MESSAGE,
)
from schemas import (
    AiChatRequest,
    AiChatResponse,
    AiGenerateRequest,
    AiGenerateResponse,
)

logger = logging.getLogger("sahambot.ai")


def create_ai_router(
    *,
    get_gemini: Callable[[], GeminiRestClient],
    verify_api_key: Callable[..., None],
    enforce_ai_rate_limit: Callable[..., None],
    sanitize_error_detail: Callable[[BaseException | str], str],
) -> APIRouter:
    router = APIRouter(tags=["Gemini AI"])
    @router.post(
        "/api/ai/generate",
        response_model=AiGenerateResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_ai_rate_limit)],
        tags=["Gemini AI"],
    )
    def ai_generate(
        request: AiGenerateRequest,
        gemini: GeminiRestClient = Depends(get_gemini),
    ) -> AiGenerateResponse:
        if not gemini.is_configured():
            raise HTTPException(
                status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                detail=UNCONFIGURED_GEMINI_MESSAGE,
            )
        if not (request.userPrompt or "").strip():
            raise HTTPException(
                status_code=getattr(status, "HTTP_422_UNPROCESSABLE_CONTENT", 422),
                detail="userPrompt tidak boleh kosong",
            )
        try:
            res = gemini.generate(
                system_prompt=request.systemPrompt,
                user_prompt=request.userPrompt,
                expect_json=request.expectJson,
                temperature=request.temperature,
            )
        except GeminiNotConfiguredError as exc:
            raise HTTPException(
                status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                detail=str(exc),
            )
        except GeminiApiError as exc:
            logger.warning("Gemini generate failed: %s", sanitize_error_detail(exc))
            raise HTTPException(
                status_code=status.HTTP_502_BAD_GATEWAY,
                detail=f"Gagal memanggil Gemini API: {sanitize_error_detail(exc)}",
            )
        except Exception as exc:
            logger.exception("Unexpected error during Gemini generate")
            raise HTTPException(
                status_code=status.HTTP_502_BAD_GATEWAY,
                detail=f"Gagal memanggil Gemini API: {sanitize_error_detail(exc)}",
            )
        return AiGenerateResponse(
            status="ok",
            text=res["text"],
            model=res["model"],
            geminiConfigured=True,
        )

    @router.post(
        "/api/ai/chat",
        response_model=AiChatResponse,
        dependencies=[Depends(verify_api_key), Depends(enforce_ai_rate_limit)],
        tags=["Gemini AI"],
    )
    def ai_chat(
        request: AiChatRequest,
        gemini: GeminiRestClient = Depends(get_gemini),
    ) -> AiChatResponse:
        if not gemini.is_configured():
            raise HTTPException(
                status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                detail=UNCONFIGURED_GEMINI_MESSAGE,
            )
        if not (request.message or "").strip():
            raise HTTPException(
                status_code=getattr(status, "HTTP_422_UNPROCESSABLE_CONTENT", 422),
                detail="message tidak boleh kosong",
            )
        history_dicts = [{"role": t.role, "text": t.text} for t in request.history]
        try:
            res = gemini.chat(
                system_prompt=request.systemPrompt,
                history=history_dicts,
                message=request.message,
                temperature=request.temperature,
            )
        except GeminiNotConfiguredError as exc:
            raise HTTPException(
                status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                detail=str(exc),
            )
        except GeminiApiError as exc:
            logger.warning("Gemini chat failed: %s", sanitize_error_detail(exc))
            raise HTTPException(
                status_code=status.HTTP_502_BAD_GATEWAY,
                detail=f"Gagal memanggil Gemini API: {sanitize_error_detail(exc)}",
            )
        except Exception as exc:
            logger.exception("Unexpected error during Gemini chat")
            raise HTTPException(
                status_code=status.HTTP_502_BAD_GATEWAY,
                detail=f"Gagal memanggil Gemini API: {sanitize_error_detail(exc)}",
            )
        return AiChatResponse(
            status="ok",
            reply=res["reply"],
            model=res["model"],
            geminiConfigured=True,
        )


    return router
