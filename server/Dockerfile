FROM python:3.12-slim

ENV DEBIAN_FRONTEND=noninteractive \
    DENO_INSTALL=/usr/local \
    PYTHONUNBUFFERED=1

RUN apt-get update && apt-get install -y --no-install-recommends \
    curl \
    unzip \
    ca-certificates \
    tmux \
    procps \
    git \
    && rm -rf /var/lib/apt/lists/*

RUN curl -fsSL https://deno.land/install.sh | sh -s -- -y --install-dir /usr/local/bin

WORKDIR /app

COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY deno.json* ./
COPY src/ ./src/
COPY bot.py ./
COPY build_set.ts* ./
COPY tools/ ./tools/

EXPOSE 18443

RUN mkdir -p data modules logs

COPY <<'ENTRYPOINT_EOF' /entrypoint.sh
#!/bin/bash
set -e

CMD="${1:-all}"

if [ "$CMD" = "server" ]; then
    echo "==> Starting Respect Auth Server..."
    exec deno run --allow-net --allow-read --allow-write --allow-env --unstable-kv src/main.ts
elif [ "$CMD" = "bot" ]; then
    echo "==> Starting Respect Discord Bot..."
    exec python3 bot.py
elif [ "$CMD" = "all" ]; then
    echo "==> Starting Respect Auth Server & Discord Bot..."
    deno run --allow-net --allow-read --allow-write --allow-env --unstable-kv src/main.ts &
    SERVER_PID=$!
    python3 bot.py &
    BOT_PID=$!

    trap 'kill -TERM $SERVER_PID $BOT_PID; wait' SIGINT SIGTERM

    wait -n $SERVER_PID $BOT_PID
else
    exec "$@"
fi
ENTRYPOINT_EOF

RUN chmod +x /entrypoint.sh

ENTRYPOINT ["/entrypoint.sh"]
CMD ["all"]
