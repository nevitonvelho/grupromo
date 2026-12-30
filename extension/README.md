# Extensão Grupromo para Chrome

Lê produtos da **Amazon, Mercado Livre e Shopee**, cria a oferta no Grupromo (título, preço, preço "de", imagem e
link de afiliado) e pode incluí-la numa campanha em andamento. Manifest V3, sem etapa de build.

## Instalar (desenvolvimento)

1. Abra `chrome://extensions` e ligue o **Modo do desenvolvedor**.
2. Clique em **Carregar sem compactação** e escolha esta pasta (`extension/`).
3. Fixe o ícone do Grupromo na barra. Clicar nele abre o painel lateral.
4. Entre com o e-mail e a senha do Grupromo. O endereço padrão é `https://app.grupromo.com.br`. Para usar outro, abra
   **Endereço do Grupromo** (fora do localhost é obrigatório usar https).

Depois de alterar os arquivos, clique em **Recarregar** no card da extensão em `chrome://extensions`.

**Distribuir aos clientes:** aumente a versão no `manifest.json`, rode `extension/empacotar.sh` e publique o frontend. O zip
fica em Configurações → Extensão do navegador.

## Uso

1. Abra a página de um produto. O painel lê o título, o preço atual, o preço "de" (se houver) e a imagem.
2. Confira e ajuste os campos. Cupom e categoria são opcionais.
3. **Link de afiliado:**
   - **Loja conectada no Grupromo** (Configurações → Lojas; Amazon e Shopee): gerado pela API, com a conta da empresa. Se a
     loja não estiver conectada ou a API falhar, vale o modo de cada loja abaixo.
   - **Amazon:** gerado com a sua tag de associado (configure uma vez em *Ajustes de afiliado*).
   - **Shopee:** gerado com o seu ID de afiliado, no formato longo `s.shopee.com.br/an_redir`. Teste um link
     antes de divulgar.
   - **Mercado Livre:** gerado pela barra de afiliados do próprio anúncio (link `meli.la`), com a sua conta de
     afiliado logada no site. Se a barra não aparecer, cole o link.
   - Em qualquer loja dá para colar o link manualmente ou, por último, usar o link do produto (sem comissão).
4. **Campanha:** escolha uma campanha ativa ou pausada que ainda tenha execuções. A oferta entra a partir da
   próxima execução; as já feitas não mudam. O limite é de 20 ofertas por campanha.
5. Clique em **Criar oferta** (ou **Criar oferta e incluir na campanha**).

Se já existir uma oferta com o mesmo título, o painel avisa e permite incluir a existente na campanha, sem
duplicar.

## Atualizar preços

- **Ao abrir um produto que já é oferta**, o painel mostra o preço no Grupromo e o preço na loja, com o botão
  **Atualizar preço**. Se a loja mostrar o produto como esgotado, aparece **Desativar oferta**: ela sai das
  próximas execuções das campanhas. Ofertas cadastradas à mão com o mesmo título podem ser **ligadas** ao
  produto, e a partir daí entram na atualização.
- **Em lote:** no painel, **Atualizar preços** abre uma aba que confere, uma a uma, as ofertas ligadas a
  produtos (por padrão as não conferidas há 24 h). Ela abre cada produto numa aba em segundo plano, com um
  intervalo entre eles, e mostra o resultado. Se a loja pedir verificação (captcha), a conferência para.
  Resolva na aba e inicie de novo.
- **Automático:** na mesma página, marque **Conferir todo dia às…**. O Chrome precisa estar aberto; a aba
  abre e fecha sozinha, e o resumo aparece no painel da extensão.
- Só desativa uma oferta quando a página mostra um aviso explícito de esgotado ou indisponível. Página que
  não carregou, ou que redirecionou para outro produto, conta como erro e não muda nada.

## Segurança

- A senha não é guardada. O login gera um **token da extensão** (30 dias, renovado com o uso) guardado só no
  armazenamento local da extensão.
- Cada chamada usa um access token de 15 minutos com escopo `extension`. Esse token só acessa ofertas,
  imagens, campanhas (listar e incluir oferta) e a consulta de produtos nas lojas conectadas, e o envio do login do Mercado Livre; nunca lê credenciais, nem acessa grupos, números, usuários ou configurações.
- Em **Configurações → Extensão do navegador**, no painel, você vê os navegadores conectados e pode
  desconectá-los. Trocar a senha ou desativar o usuário também desconecta todos.
- A extensão só lê a página quando o painel está aberto e não envia o HTML dela. Só lê cookies em **Enviar meu login do
  Mercado Livre** (Ajustes de afiliado): pede a permissão no clique, envia os cookies desse site ao Grupromo e devolve a permissão. A imagem
  é baixada pela extensão e enviada ao Grupromo (o servidor não baixa por ela).

## Testes

```bash
node --test extension/tests/*.test.mjs   # usa o jsdom instalado em frontend/node_modules
```

## Estrutura

| Caminho | Função |
| --- | --- |
| `manifest.json` | Permissões: lojas, CDNs das imagens, Grupromo em produção, localhost; outros servidores são pedidos ao conectar |
| `background.js` | Abre o painel lateral ao clicar no ícone |
| `panel/` | Interface (login, formulário da oferta, campanhas, ajustes) |
| `page/collect.js` | Lê o produto na página (injetado só quando o painel ou o lote pedem) |
| `batch/` | Atualização de preços em lote e conferência automática diária |
| `page/affiliate-meli.js` | Gera o link `meli.la` pela barra de afiliados do Mercado Livre |
| `lib/core.js` | Funções puras: preços, lojas, links de afiliado (testadas) |
| `lib/api.js` | Cliente da API: login, renovação do token, upload |
