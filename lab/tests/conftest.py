import sys
from pathlib import Path

# Los módulos del laboratorio no son un paquete: se importan por su carpeta (como hace app.py).
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
