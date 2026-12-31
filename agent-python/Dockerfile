FROM python:3.15-slim
WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY agent.py .
RUN useradd --system --uid 10001 app
USER app
ENTRYPOINT ["python", "agent.py"]
