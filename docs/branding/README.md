# AirLace — identidade visual

O ícone aprovado é a fonte visual. `airlace-icon.webp` contém o artwork com transparência nas bordas, em 256 × 256 pixels, sem metadados pessoais. `airlace-tv.webp` é o banner 320 × 180, derivado do ícone aprovado e do nome AirLace. O Android usa a mesma imagem para o ícone do painel e fallback do launcher, com uma moldura adaptativa e vetor monocromático para temas. O Windows gera um ICO de múltiplos tamanhos a partir do mesmo artwork.

Não altere identificadores persistentes, alias de criptografia, namespace JNI, certificado, tarefa Windows, SSID DIRECT-LK ou protocolo ao alterar a marca. O pacote público mantém compatibilidade com o LinkKeep.

`python3 tools/check-brand.py` verifica as cópias do ícone e a identidade de distribuição; `python tools/render_icons.py --windows` (Pillow 11.3.0) prepara o recurso ICO.
