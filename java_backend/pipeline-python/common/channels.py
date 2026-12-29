from __future__ import annotations

import logging
from concurrent.futures import ThreadPoolExecutor

from common import discord, telegram

logger = logging.getLogger("pipeline_alerts")

CHANNELS = {"Discord": discord, "텔레그램": telegram}
BEST_FIRST = (discord.SENT, discord.UNCONFIRMED, discord.FAILED, discord.OFF)


def send_one(name: str, payload: dict) -> tuple[str, int]:
    try:
        status, attempts = CHANNELS[name].send(payload)
    except Exception:
        status, attempts = discord.FAILED, 0
    if status not in (discord.SENT, discord.OFF):
        logger.warning("%s 알림이 도착했는지 확인하지 못했습니다. 결과=%s", name, status)
    return status, attempts


def send(payload: dict) -> tuple[str, int]:
    with ThreadPoolExecutor(len(CHANNELS)) as pool:
        results = list(pool.map(lambda name: send_one(name, payload), CHANNELS))
    best = min((status for status, _ in results), key=BEST_FIRST.index)
    return best, max(attempts for _, attempts in results)
