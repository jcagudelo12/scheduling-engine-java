# Universidad simulada (solo desarrollo). Ver university/README.md.
FROM python:3.12-slim
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1
WORKDIR /srv
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY app ./app
COPY db ./db
COPY seed.py .
# bench/ se monta en /bench (solo lectura) desde docker-compose.yml: de ahí salen planes.json y los ayudantes del escenario.
EXPOSE 8070
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8070"]
