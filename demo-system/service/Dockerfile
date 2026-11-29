FROM python:3.12-alpine

WORKDIR /app
COPY app.py .
EXPOSE 8080

HEALTHCHECK --interval=2s --timeout=1s --start-period=1s --retries=1 CMD ["wget", "-Y", "off", "-q", "-O", "/dev/null", "http://127.0.0.1:8080/health"]
CMD ["python", "app.py"]
