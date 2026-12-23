# BananaShot 2.1.0

## A detecção encontra mais pontos

A detecção agora olha uma segunda vez os espaços entre os pontos que encontrou. Nos nossos testes, o primeiro resultado tinha mais de 99 % dos pontos (98 % na 2.0.0).

Essa segunda olhada leva mais tempo. Para uma execução mais rápida, abra **Mais opções** na aba Detectar e desligue **Procurar pontos perdidos**.

## Ela pode usar sua placa de vídeo

Num PC com Windows e placa de vídeo dedicada, ou num Mac com Apple Silicon, a detecção agora pode rodar na placa de vídeo. No nosso notebook de testes, uma hora de vídeo levou cerca de 30 minutos com a placa de vídeo e cerca de 50 minutos sem ela. Se a placa de vídeo não funcionar bem, o app usa o processador.

## Quem saca, e de qual lado

A detecção agora lê o sacador e o lado do saque em muito mais pontos. Numa partida de teste, ela encontrou o sacador em 149 de 150 pontos (98 na 2.0.0). Quando o saque não bate com o placar, a revisão mostra onde o erro pode estar.

## Pequenas melhorias e correções

- **Mais opções** na aba Detectar: o tempo antes e depois de cada rali, **Procurar pontos perdidos** e **Usar a GPU**. Se você é novo no app, cada ponto começa 0,5 s antes do rali.
- O tempo no botão **Iniciar detecção** muda conforme suas escolhas.
- A detecção depende menos do som do vídeo.
- Depois de uma detecção que deu errado, o app pode pedir que você conte ao autor. Nada é enviado até você clicar em **Enviar**.
- Windows: se faltar um arquivo da detecção, o app diz qual é e o que fazer.
