import sys
from pathlib import Path

# Los módulos del laboratorio no son un paquete: se importan por su carpeta (como hace app.py).
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))


import pytest  # noqa: E402


@pytest.fixture(autouse=True)
def demo_is_off(monkeypatch):
    """Ninguna prueba toca el Docker real: por defecto la demo está apagada. test_demo.py lo cambia donde importa."""
    import demo
    monkeypatch.setattr(demo, "stack_up", lambda: False)
    monkeypatch.setattr(demo, "containers", lambda: [])
    demo.invalidate_cache()
