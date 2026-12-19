FROM python:3.11-slim
WORKDIR /srv
COPY ai-inference/requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY ai-inference/app /srv/app
EXPOSE 8000
CMD ["uvicorn","app.main:app","--host","0.0.0.0","--port","8000"]
