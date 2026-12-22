// Injetado na aba ativa só quando o painel da extensão pede (chrome.scripting). Lê o produto visível:
// título, preço atual, preço "de" (riscado) e imagem. Não lê cookies nem envia nada por conta própria.
(() => {
  const clean = (v) => String(v ?? '').replace(/\s+/g, ' ').trim();
  const visible = (n) => Boolean(n && n.getClientRects().length);
  const struck = (n) => {
    for (let e = n; e && e !== document.body; e = e.parentElement) {
      if (e.matches('s, del') || String(getComputedStyle(e).textDecorationLine || '').includes('line-through')) return true;
    }
    return false;
  };
  function money(raw) {
    const text = clean(raw);
    const br = text.match(/(\d{1,3}(?:\.\d{3})+|\d+),(\d{2})(?!\d)/);
    if (br) return Number(`${br[1].replaceAll('.', '')}.${br[2]}`);
    const plain = text.match(/^(?:R\$\s*)?(\d+)(?:\.(\d{2}))?$/);
    return plain ? Number(`${plain[1]}.${plain[2] || '00'}`) : null;
  }
  const meta = (sel) => document.querySelector(sel)?.getAttribute('content') || '';
  const fail = (message) => {
    throw new Error(message);
  };
  // Aviso explícito de produto esgotado/indisponível: só esse texto desativa uma oferta.
  const OUT = /(produto |este produto |)(esgotado|indispon[ií]vel|não disponível|sem estoque)|publicação (pausada|finalizada)|anúncio (pausado|finalizado)|currently unavailable/i;
  const saysUnavailable = (selector) => [...document.querySelectorAll(selector)]
    .some((n) => visible(n) && OUT.test(clean(n.textContent).slice(0, 200)));

  function amazon() {
    if (document.querySelector("#captchacharacters, form[action*='validateCaptcha']")) {
      fail('Conclua a verificação da Amazon e abra o produto.');
    }
    const title = clean(document.querySelector('#productTitle')?.textContent);
    if (!title) fail('Abra a página de um produto da Amazon (não a busca).');
    // A caixa de compra (#corePrice_feature_div) vem antes no HTML, mas não traz o preço "De:":
    // a ordem aqui é de prioridade, com o bloco principal (coluna central) primeiro.
    const boxes = ['#corePriceDisplay_desktop_feature_div', '#corePriceDisplay_mobile_feature_div', '#corePrice_desktop',
      '#apex_desktop', '#apex_mobile', '#corePrice_feature_div'].flatMap((s) => [...document.querySelectorAll(s)]);
    const inBoxes = (selector) => boxes.flatMap((b) => [...b.querySelectorAll(selector)]);
    let price = null;
    for (const node of boxes.length ? inBoxes('.priceToPay, .a-price:not(.a-text-price)')
      : document.querySelectorAll('.priceToPay, .a-price:not(.a-text-price)')) {
      if (!visible(node) || node.closest('#aod-container')) continue;
      price = money(node.querySelector('.a-offscreen')?.textContent)
        || money(`${clean(node.querySelector('.a-price-whole')?.textContent).replace(/[^\d.]/g, '')},${clean(node.querySelector('.a-price-fraction')?.textContent) || '00'}`);
      if (price) break;
    }
    if (!price) price = money(document.querySelector('#priceblock_dealprice, #priceblock_ourprice')?.textContent);
    if (!price && (document.querySelector('#outOfStock') || saysUnavailable('#availability'))) {
      return { title, unavailable: true };
    }
    if (!price) fail('O preço principal não aparece na página. Escolha a variação ou confira se o produto está disponível.');
    let original = null;
    // Só o preço riscado do próprio produto (não o total parcelado, o preço por unidade nem anúncios).
    for (const node of inBoxes('.basisPrice .a-offscreen, .a-text-price[data-a-strike="true"] .a-offscreen')) {
      const v = money(node.textContent);
      if (v && v > price) {
        original = v;
        break;
      }
    }
    const img = document.querySelector('#landingImage, #imgTagWrapperId img, #main-image');
    let imageUrl = img?.getAttribute('data-old-hires') || '';
    if (!imageUrl && img?.getAttribute('data-a-dynamic-image')) {
      try {
        const sizes = Object.entries(JSON.parse(img.getAttribute('data-a-dynamic-image')));
        sizes.sort((a, b) => b[1][0] * b[1][1] - a[1][0] * a[1][1]);
        imageUrl = sizes[0]?.[0] || '';
      } catch { /* usa o src abaixo */ }
    }
    return { title, price, originalPrice: original, imageUrl: imageUrl || img?.currentSrc || img?.src || '' };
  }

  function mercadoLivre() {
    if (document.querySelector('form[action*="captcha"], #captcha, .g-recaptcha') || /account-verification|\/login/.test(location.pathname)) {
      fail('Conclua a verificação do Mercado Livre e abra o produto.');
    }
    const title = clean(document.querySelector('.ui-pdp-title')?.textContent);
    if (!title) fail('Abra a página de um produto do Mercado Livre (na vitrine, clique no produto).');
    const amount = (node) => {
      const fraction = clean(node?.querySelector('.andes-money-amount__fraction')?.textContent).replace(/\D/g, '');
      const cents = clean(node?.querySelector('.andes-money-amount__cents')?.textContent) || '00';
      return fraction && /^\d{2}$/.test(cents) ? Number(`${fraction}.${cents}`) : null;
    };
    const line = document.querySelector('.ui-pdp-price__second-line');
    const price = amount(line?.querySelector('.andes-money-amount:not(.andes-money-amount--previous)'));
    if (!price && saysUnavailable('.ui-pdp-message, .andes-message, .ui-pdp-stock-information, .ui-pdp-buybox, .ui-pdp-container__row--paused')) {
      return { title, unavailable: true };
    }
    if (!price) fail('O preço principal não aparece. Aguarde a página carregar ou escolha a variação.');
    const prev = document.querySelector('.ui-pdp-price__original-value, .ui-pdp-price__main-container .andes-money-amount--previous');
    const original = amount(prev?.matches('.andes-money-amount') ? prev : prev?.querySelector('.andes-money-amount') || prev);
    const img = document.querySelector('.ui-pdp-gallery__figure img');
    const imageUrl = img?.getAttribute('data-zoom') || img?.getAttribute('src') || meta('meta[property="og:image"]');
    return { title, price, originalPrice: original && original > price ? original : null, imageUrl };
  }

  function shopee() {
    if (/captcha|verify|buyer\/login/i.test(location.pathname) || document.querySelector('#captcha, .g-recaptcha, iframe[src*="captcha"]')) {
      fail('Conclua a verificação da Shopee e abra o produto.');
    }
    if (!/^\/product\/\d+\/\d+(?:\/|$)/.test(location.pathname) && !/-i\.\d+\.\d+(?:\/|$)/.test(location.pathname)) {
      fail('Abra a página de um produto da Shopee.');
    }
    const heading = document.querySelector('h1, [data-testid="product-title"]');
    const title = clean(heading?.textContent) || clean(meta('meta[property="og:title"]'));
    if (!title) fail('Aguarde a página do produto da Shopee carregar.');
    // Preços próximos ao título: o maior texto em R$ não riscado é o atual; o riscado é o "de".
    const top = heading?.getBoundingClientRect();
    const current = [];
    const previous = [];
    const walker = document.createTreeWalker(document.querySelector('main, [role="main"]') || document.body, NodeFilter.SHOW_TEXT);
    while (walker.nextNode()) {
      const node = walker.currentNode.parentElement;
      let raw = clean(walker.currentNode.textContent);
      if (!node || node.closest('script, style, button, [aria-hidden="true"]')) continue;
      if (raw === 'R$' || /^\d[\d.]*,\d{2}$/.test(raw)) {
        const ctx = clean(node.parentElement?.textContent);
        if (ctx.length < 60 && ctx.includes('R$')) raw = ctx;
      }
      if (!raw.startsWith('R$') || raw.length > 60) continue;
      const rect = node.getBoundingClientRect();
      if (!rect.width || (top && (rect.top < top.top - 10 || rect.top > top.bottom + 400))) continue;
      if (/\d\s*[-–]\s*(?:R\$)?\s*\d/.test(raw)) {
        if (!struck(node)) fail('Escolha uma variação com preço único na Shopee antes de importar.');
        continue;
      }
      const value = money(raw);
      if (!value) continue;
      (struck(node) ? previous : current).push({ value, font: parseFloat(getComputedStyle(node).fontSize) || 0 });
    }
    current.sort((a, b) => b.font - a.font);
    const price = current[0]?.value || null;
    const soldOut = [...document.querySelectorAll('button, [role="button"], main div, main span')]
      .some((n) => visible(n) && n.children.length === 0 && /^(produto )?esgotado$/i.test(clean(n.textContent)));
    if (soldOut) return { title, unavailable: true };
    if (!price) fail('Não consegui ler um preço único na Shopee. Aguarde o carregamento ou escolha a variação.');
    const original = previous.map((p) => p.value).find((v) => v > price) || null;
    const imageUrl = meta('meta[property="og:image"]')
      || [...document.querySelectorAll('main img')].find((i) => i.getBoundingClientRect().width >= 200)?.src || '';
    return { title, price, originalPrice: original, imageUrl };
  }

  globalThis.grupixCollect = () => {
    const host = location.hostname;
    let data;
    if (/(^|\.)amazon\.com\.br$/.test(host)) data = { store: 'AMAZON', ...amazon() };
    else if (/(^|\.)mercadolivre\.com\.br$/.test(host)) data = { store: 'MERCADO_LIVRE', ...mercadoLivre() };
    else if (/(^|\.)shopee\.com\.br$/.test(host)) data = { store: 'SHOPEE', ...shopee() };
    else fail('Abra um produto da Amazon, Mercado Livre ou Shopee.');
    let imageUrl = '';
    try {
      const u = new URL(data.imageUrl || '', location.href);
      if (u.protocol === 'https:') imageUrl = u.href;
    } catch { /* sem imagem */ }
    return { originalPrice: null, ...data, price: data.price ?? null, unavailable: Boolean(data.unavailable), imageUrl, pageUrl: location.href };
  };
})();
