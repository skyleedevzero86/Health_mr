from __future__ import annotations

import re

from common import discord

TOKEN_KEY = "TELEGRAM_BOT_TOKEN"
CHAT_KEY = "TELEGRAM_CHAT_ID"
SERVER = "https://api.telegram.org"
TOKEN = re.compile(r"\d{5,20}:[A-Za-z0-9_-]{30,100}")
CHAT = re.compile(r"-?\d{1,20}|@[A-Za-z0-9_]{5,32}")
LONGEST = 4000


def as_text(payload: dict) -> str:
    lines = []
    for embed in payload.get("embeds", []):
        lines += [embed["title"], ""]
        lines += [f"{field['name']}: {field['value']}" for field in embed["fields"]]
    return "\n".join(lines)[:LONGEST]


def send(payload: dict) -> tuple[str, int]:
    token, chat = discord.load_setting(TOKEN_KEY), discord.load_setting(CHAT_KEY)
    if token is None and chat is None:
        return discord.OFF, 0
    if not (token and chat and TOKEN.fullmatch(token) and CHAT.fullmatch(chat)):
        return discord.FAILED, 0
    message = {"chat_id": chat, "text": as_text(payload), "link_preview_options": {"is_disabled": True}}
    return discord.send_to(f"{SERVER}/bot{token}/sendMessage", message)
