import sys
from pathlib import Path

# El generador no es un paquete: se importa por su carpeta.
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
