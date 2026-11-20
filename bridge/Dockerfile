FROM python:3.13-slim

# openssl makes the self-signed certificate on first start.
RUN apt-get update \
 && apt-get install -y --no-install-recommends openssl \
 && rm -rf /var/lib/apt/lists/* \
 && groupadd --system --gid 10001 bridge \
 && useradd --system --uid 10001 --gid 10001 --no-create-home --shell /usr/sbin/nologin bridge \
 && mkdir /data && chown bridge:bridge /data && chmod 755 /data

COPY bridge.py /app/bridge.py

# Starts as root only to take over /data (CasaOS creates app folders as root),
# then bridge.py switches to the "bridge" user (uid 10001) before it opens the port.
ENV VIGORE_DATA=/data PYTHONUNBUFFERED=1 PYTHONDONTWRITEBYTECODE=1
EXPOSE 8787
CMD ["python", "/app/bridge.py"]
