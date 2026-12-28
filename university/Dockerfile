# Universidad simulada (solo desarrollo). Ver university/README.md.
FROM python:3.14.11-slim@sha256:6d1ef73b35eb9aa9e2e268517bc82e2e8ec7a74dbac397b46c70b020331084d0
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
