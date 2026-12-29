# BananaShot 2.1.0

## A detecção encontra mais pontos

![Mais opções na aba Detectar: o tempo antes e depois do rali, Procurar pontos perdidos e Usar a GPU](options.png)

A detecção agora olha uma segunda vez os espaços entre os pontos que encontrou. Nos nossos testes, ela agora encontra cerca de 99 % dos pontos. Alguns aparecem como pontos possíveis, e você decide.

Essa segunda olhada leva mais tempo. Para uma execução mais rápida, com menos precisão, abra **Mais opções** na aba Detectar e desligue **Procurar pontos perdidos**.

## Ela pode usar sua placa de vídeo

![Uma bola de tênis acima de um chip de computador brilhante](gpu.png)

Tanto no Windows quanto no Mac, a detecção agora pode rodar na placa de vídeo. Nos nossos testes, ela levou cerca de 50 % menos tempo. Se a placa de vídeo não funcionar bem, o app usa o processador.

## Quem saca, e de qual lado

A detecção agora lê o sacador e o lado do saque em muito mais pontos. Nos nossos testes, ela agora encontra o sacador em cerca de 98 % dos pontos, contra cerca de 65 % na 2.0.0. Quando o saque não bate com o placar, a revisão mostra onde o erro pode estar.

## Cada ponto em um vídeo separado

Quer terminar o vídeo em outro editor? Na aba Exportar, selecione **Só pontos** ou **Só favoritos**, clique na seta ao lado de **Iniciar exportação** e selecione **Exportar pontos como vídeos separados**. Cada ponto vira um arquivo separado, com o placar e os comentários se estiverem ligados.

## Arquivos de vídeo diferentes na mesma partida

Nossos usuários pediram isso. Os arquivos de vídeo de uma partida agora podem ter outra taxa de quadros (por exemplo, 30 e 50 fps), outro som ou nenhum som. A exportação pode usar a maior taxa de quadros dos arquivos. Se um arquivo tiver outro tamanho de imagem, outra rotação ou outro formato de vídeo, o app diz qual é.

Nós mesmos não temos arquivos de vídeo assim. Se você tiver alguns, teste e conte para nós como funciona: abra **Mais**, depois **Contato**, e clique em **Enviar feedback**.

## Pequenas melhorias e correções

- Em Cores e Enquadramento, a barra de busca agora mostra só a parte recortada do vídeo, como na aba Pontos.
- Pré-visualização da exportação: você pode aumentar a janela, ela mostra o número do ponto que está tocando, e **Ir para o ponto** abre esse ponto na aba Pontos.
- Projetos de outros esportes não têm mais a aba Detectar. Pedimos desculpas por ter parecido que a detecção funcionava com outros esportes. Ela é só para tênis e, infelizmente, no momento não podemos oferecê-la para outros esportes.
- **Mais opções** na aba Detectar: o tempo antes e depois de cada rali, **Procurar pontos perdidos** e **Usar a GPU**. Se você é novo no app, cada ponto começa 0,5 s antes do rali.
- O tempo no botão **Iniciar detecção** muda conforme suas escolhas.
- Se uma detecção não for bem, o app pode perguntar o que deu errado. Nada é enviado até você clicar em **Enviar**.
- Windows: se faltar um arquivo da detecção, o app diz qual é e o que fazer.
- Revisão: a estrela e a tecla A marcam um ponto como favorito, como na aba Pontos. Quando todos os pontos estão revisados, você pode concluir a revisão, e os pontos possíveis ficam salvos.
- Revisão: um clique em um vencedor num ponto possível agora o transforma em um ponto com esse vencedor. Antes, o clique ia para o ponto anterior.
- O tempo restante de uma detecção fica mais perto do tempo real, e a barra de progresso não volta mais.
- Se você cortar um vídeo que gravou com o celular na vertical, o corte agora pega a parte certa da imagem, na pré-visualização e na exportação.
- Vídeos com pontos encontrados pela detecção agora têm uma pequena marca d’água do BananaShot. Ela ajuda mais pessoas a conhecer o app. Você pode desativá-la a qualquer momento, de graça, em **Configurações do placar**.
