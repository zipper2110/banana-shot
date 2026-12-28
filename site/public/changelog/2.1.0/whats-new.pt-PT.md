# BananaShot 2.1.0

## A deteção encontra mais pontos

![Mais opções no separador Detetar: o tempo antes e depois da troca de bola, Procurar pontos perdidos e Usar a GPU](options.png)

A deteção agora olha uma segunda vez para os espaços entre os pontos que encontrou. Nos nossos testes, agora encontra cerca de 99 % dos pontos. Alguns aparecem como pontos possíveis, e a decisão é sua.

Esta segunda passagem demora mais tempo. Para uma execução mais rápida, abra **Mais opções** no separador Detetar e desligue **Procurar pontos perdidos**.

## Pode usar a sua placa gráfica

Num PC com Windows e placa gráfica dedicada, ou num Mac com Apple Silicon, a deteção pode agora correr na placa gráfica. No nosso portátil de testes, uma hora de vídeo demorou de 30 a 40 minutos com a placa gráfica, e cerca de 50 minutos ou mais sem ela. Se a placa gráfica não funcionar bem, a aplicação usa o processador.

## Quem serve, e de que lado

A deteção agora lê o servidor e o lado do serviço em muito mais pontos. Num jogo de teste, encontrou o servidor em 149 de 150 pontos (98 na 2.0.0). Quando o serviço não condiz com o resultado, a revisão mostra onde o erro pode estar.

## Cada ponto num vídeo separado

Quer terminar o vídeo noutro editor? No separador Exportar, selecione **Só pontos** ou **Só favoritos**, clique na seta ao lado de **Iniciar exportação** e selecione **Exportar pontos como vídeos separados**. Cada ponto passa a ser um ficheiro separado, com o marcador e os comentários se estiverem ligados.

## Pequenas melhorias e correções

- Os vídeos com pontos encontrados pela deteção têm agora uma pequena marca de água do BananaShot. Ajuda mais pessoas a conhecer a aplicação. Pode desativá-la a qualquer momento, gratuitamente, em **Definições do marcador**.
- Vários ficheiros de vídeo de uma partida podem agora ter outra taxa de fotogramas (por exemplo, 30 e 50 fps), outro som ou nenhum som. A exportação pode usar a maior taxa de fotogramas dos ficheiros. Se um ficheiro tiver outro tamanho de imagem, outra rotação ou outro formato de vídeo, a aplicação diz qual é.
- **Mais opções** no separador Detetar: o tempo antes e depois de cada troca de bola, **Procurar pontos perdidos** e **Usar a GPU**. Se é novo na aplicação, cada ponto começa 0,5 s antes da troca de bola.
- O tempo no botão **Iniciar deteção** muda com as suas escolhas.
- Se uma deteção correr mal, a aplicação pode perguntar-lhe o que falhou. Nada é enviado até clicar em **Enviar**.
- Windows: se faltar um ficheiro da deteção, a aplicação diz-lhe qual e o que fazer.
- Em Cores e Enquadramento, a barra de pesquisa mostra agora só a parte cortada do vídeo, como no separador Pontos.
- Pré-visualização da exportação: pode aumentar a janela, ela mostra o número do ponto que está a ser reproduzido, e **Ir para o ponto** abre esse ponto no separador Pontos.
- Revisão: a estrela e a tecla A marcam um ponto como favorito, como no separador Pontos. Quando todos os pontos estiverem revistos, pode concluir a revisão, e os pontos possíveis ficam guardados.
- Revisão: um clique num vencedor num ponto possível transforma-o agora num ponto com esse vencedor. Antes, o clique ia para o ponto anterior.
- O tempo restante de uma deteção está mais perto do tempo real, e a barra de progresso já não volta atrás.
- Os projetos de outros desportos não têm o separador Detetar, porque a deteção é só para ténis.
- Um recorte num vídeo com uma etiqueta de rotação, por exemplo um vídeo de telemóvel gravado na vertical, fica agora certo na pré-visualização e na exportação.
