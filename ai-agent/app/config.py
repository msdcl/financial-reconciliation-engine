from pydantic_settings import BaseSettings


class Settings(BaseSettings):
    # --- API ---
    host: str = "0.0.0.0"
    port: int = 8090

    # --- LLM ---
    openai_api_key: str = ""
    openai_model: str = "gpt-4o-mini"
    openai_embedding_model: str = "text-embedding-3-small"

    # --- Database (same Postgres as backend, with pgvector extension) ---
    db_host: str = "localhost"
    db_port: int = 5432
    db_name: str = "reconciliation"
    db_user: str = "recon"
    db_password: str = "recon_secret"

    @property
    def database_url(self) -> str:
        return f"postgresql+asyncpg://{self.db_user}:{self.db_password}@{self.db_host}:{self.db_port}/{self.db_name}"

    @property
    def database_url_sync(self) -> str:
        return f"postgresql+psycopg2://{self.db_user}:{self.db_password}@{self.db_host}:{self.db_port}/{self.db_name}"

    # --- Redis ---
    redis_host: str = "localhost"
    redis_port: int = 6379

    # --- Kafka ---
    kafka_bootstrap_servers: str = "localhost:9092"
    kafka_group_id: str = "ai-agent"

    # --- Backend API (Java service) ---
    backend_base_url: str = "http://localhost:8080"
    backend_username: str = "demo"
    backend_password: str = "demo123"

    # --- Guardrails ---
    rate_limit_per_minute: int = 30
    rate_limit_per_account_per_minute: int = 10
    max_monthly_cost_usd: float = 50.0
    fallback_on_llm_failure: bool = True

    # --- RAG ---
    similarity_threshold: float = 0.75
    max_similar_cases: int = 5

    model_config = {"env_prefix": "AI_AGENT_", "env_file": ".env"}


settings = Settings()
