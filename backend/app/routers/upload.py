from fastapi import APIRouter, Request, Response
from app.services.ingestao import processar_upload_torque
from loguru import logger

router = APIRouter(tags=["Torque Pro Ingestao"])

@router.get("/upload")
async def torque_upload(request: Request):
    """
    Endpoint de ingestão de dados em tempo real do Torque Pro.
    Exemplo: GET /upload?eml=user@mail.com&id=12345&time=1690000000000&kff100c=2500&kff1001=60&kff1005=88
    Retorna sempre 'OK!' em formato texto puro conforme exigido pelo Torque Pro.
    """
    params = dict(request.query_params)
    client_ip = request.client.host if request.client else "127.0.0.1"

    try:
        sucesso, msg = await processar_upload_torque(params, client_ip)
    except Exception as e:
        logger.error(f"Erro no processamento do upload: {e}")
        # Mesmo em caso de erro interno, retornamos OK! para o Torque Pro não travar
        return Response(content="OK!", media_type="text/plain")

    return Response(content="OK!", media_type="text/plain")
