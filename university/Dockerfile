# Universidad simulada (solo desarrollo). Ver university/README.md.
FROM python:3.14.11-slim@sha256:03d49e06b761277805c529646a538515c22d7b1e2240fc62b704b0e027a2ae2e
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1
# Usuario sin privilegios (docker-compose.yml lo reemplaza por el de quien lanza el script, con `user:`).
RUN useradd --system --uid 10001 --no-create-home --shell /usr/sbin/nologin universidad
WORKDIR /srv
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY app ./app
COPY db ./db
COPY seed.py .
# bench/ se monta en /bench (solo lectura) desde docker-compose.yml: de ahí salen planes.json y los ayudantes del escenario.
USER universidad
EXPOSE 8070
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8070"]
