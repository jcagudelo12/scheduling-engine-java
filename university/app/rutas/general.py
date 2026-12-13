from fastapi import APIRouter, Depends

from .. import esquemas
from ..deps import conexion

router = APIRouter()


@router.get("/salud", tags=["general"], summary="Estado del servicio", response_model=esquemas.Salud)
def salud(con=Depends(conexion)):
    con.execute("SELECT 1")
    return {"estado": "ok"}
