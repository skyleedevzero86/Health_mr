import pytest

from common import discord, telegram


@pytest.fixture(autouse=True)
def no_real_alerts(monkeypatch):
    for key in (discord.WEBHOOK_KEY, telegram.TOKEN_KEY, telegram.CHAT_KEY):
        monkeypatch.setenv(key, "")
