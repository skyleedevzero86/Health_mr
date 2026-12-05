import com.cloudbees.plugins.credentials.CredentialsScope
import com.cloudbees.plugins.credentials.SystemCredentialsProvider
import com.cloudbees.plugins.credentials.domains.Domain
import org.jenkinsci.plugins.plaincredentials.impl.StringCredentialsImpl
import hudson.util.Secret

def provider = SystemCredentialsProvider.getInstance()
def store = provider.getStore()

def upsertSecretText = { String id, String description, String value ->
    if (value == null || value.trim().isEmpty()) {
        return
    }

    def existing = provider.credentials.find { it.id == id }
    def credential = new StringCredentialsImpl(
        CredentialsScope.GLOBAL,
        id,
        description,
        Secret.fromString(value)
    )

    if (existing != null) {
        store.updateCredentials(Domain.global(), existing, credential)
    } else {
        store.addCredentials(Domain.global(), credential)
    }
}

def tokenId = System.getenv('TELEGRAM_CREDENTIALS_TOKEN_ID') ?: 'telegram-bot-token'
def chatIdId = System.getenv('TELEGRAM_CREDENTIALS_CHAT_ID') ?: 'telegram-chat-id'

upsertSecretText(
    tokenId,
    'Health_mr Telegram Bot Token',
    System.getenv('TELEGRAM_BOT_TOKEN')
)
upsertSecretText(
    chatIdId,
    'Health_mr Telegram Chat ID',
    System.getenv('TELEGRAM_CHAT_ID')
)

provider.save()
