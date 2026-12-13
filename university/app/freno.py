"""Freno progresivo contra la adivinación de claves en POST /auth/login.

Los códigos de estudiante son consecutivos (E000001, E000002...): adivinar la clave de una cuenta es solo cuestión de intentos. El
freno cuenta, POR CÓDIGO, las claves erróneas seguidas. Con `fallos_max` (5) fallos, ese código queda bloqueado `base` segundos
(30); cada fallo más duplica el bloqueo (60, 120, 240...) hasta `tope` (15 min). Mientras está bloqueado se rechaza el intento
SIN verificar la clave (ni siquiera la correcta: si no, el atacante seguiría adivinando) y sin tocar la base. Una clave correcta,
o una hora sin fallos, borra el historial.

Se cuenta por el código que se ENVÍA, exista o no: así el freno no delata qué códigos existen.

Vive en la memoria del proceso: es lo más barato (un inicio de sesión correcto no cuesta ninguna consulta más) y la imagen arranca
con un solo proceso. Con `--workers N` cada proceso cuenta por su lado: el límite real puede ser hasta N veces mayor, sin más
consecuencias. Un reinicio lo borra. Limitaciones asumidas: (1) un tercero puede bloquear una cuenta ajena a propósito, como máximo
15 minutos por vez; (2) los intentos que ya están verificando su clave a la vez no se ven entre sí: caben tantos como
`UNIVERSIDAD_LOGIN_SIMULTANEOS` + los que esperan turno, no más de los hilos del proceso."""
import threading
import time
from collections import OrderedDict
from math import ceil


class FrenoLogin:
    def __init__(self, fallos_max: int = 5, base: float = 30.0, tope: float = 900.0, olvido: float = 3600.0,
                 max_codigos: int = 50_000, reloj=time.monotonic):
        self.fallos_max, self.base, self.tope, self.olvido, self.max_codigos, self.reloj = fallos_max, base, tope, olvido, max_codigos, reloj
        self._por_codigo: OrderedDict[str, list] = OrderedDict()   # codigo -> [fallos, instante del último fallo, bloqueado hasta]
        self._candado = threading.Lock()

    @property
    def activo(self) -> bool:
        return self.fallos_max > 0

    def espera(self, codigo: str) -> int:
        """Segundos (enteros, hacia arriba) que faltan para poder volver a intentarlo; 0 si se puede intentar ya."""
        if not self.activo:
            return 0
        with self._candado:
            e = self._por_codigo.get(codigo)
            return max(0, ceil(e[2] - self.reloj())) if e else 0

    def fallo(self, codigo: str) -> None:
        if not self.activo:
            return
        ahora = self.reloj()
        with self._candado:
            e = self._por_codigo.pop(codigo, None)
            if e is None or ahora - e[1] > self.olvido:
                e = [0, ahora, 0.0]
            e[0] += 1
            e[1] = ahora
            if e[0] >= self.fallos_max:
                e[2] = ahora + min(self.tope, self.base * 2 ** (e[0] - self.fallos_max))
            self._por_codigo[codigo] = e   # al final: los más recientes quedan al final
            if len(self._por_codigo) > self.max_codigos:
                self._podar(ahora)

    def exito(self, codigo: str) -> None:
        if self.activo and codigo in self._por_codigo:   # lectura sin candado: lo común es que no esté
            with self._candado:
                self._por_codigo.pop(codigo, None)

    def _podar(self, ahora: float) -> None:
        """Pasado el tope de códigos (alguien probando miles de códigos distintos): primero se olvida lo vencido y, si no basta, lo más antiguo."""
        for c in [c for c, e in self._por_codigo.items() if ahora - e[1] > self.olvido and e[2] <= ahora]:
            del self._por_codigo[c]
        while len(self._por_codigo) > self.max_codigos:
            self._por_codigo.popitem(last=False)
