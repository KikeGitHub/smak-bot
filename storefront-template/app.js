(() => {
  const cfg = window.STOREFRONT_CONFIG || {};
  const apiBase = (cfg.apiBaseUrl || '').replace(/\/$/, '');
  const tenantId = cfg.tenantId || 'pasteleria-cdmx';

  const SESSION_KEY = `smakbot_web_session_${tenantId}`;
  const ATTR_KEY = `smakbot_utm_attr_${tenantId}`;
  const CONSENT_KEY = `smakbot_consent_${tenantId}`;

  let storefront = null;
  let selectedCategory = 'Todos';
  let chatStarted = false;
  let trackingActive = false;

  function getOrCreateSessionId() {
    let sid = sessionStorage.getItem(SESSION_KEY);
    if (!sid) {
      sid = `sf-${Date.now()}-${Math.random().toString(36).slice(2, 9)}`;
      sessionStorage.setItem(SESSION_KEY, sid);
    }
    return sid;
  }

  function captureUtmAttribution() {
    const existing = sessionStorage.getItem(ATTR_KEY);
    if (existing) {
      try { return JSON.parse(existing); } catch (_) {}
    }
    const qs = new URLSearchParams(window.location.search);
    const attr = {
      utmSource: qs.get('utm_source'),
      utmMedium: qs.get('utm_medium'),
      utmCampaign: qs.get('utm_campaign'),
      utmContent: qs.get('utm_content'),
      utmTerm: qs.get('utm_term'),
      fbclid: qs.get('fbclid'),
      gclid: qs.get('gclid'),
      landingPage: window.location.href,
      referrer: document.referrer || null
    };
    sessionStorage.setItem(ATTR_KEY, JSON.stringify(attr));
    return attr;
  }

  const sessionId = getOrCreateSessionId();
  const attribution = captureUtmAttribution();

  function trackEvent(gaName, metaName, params = {}) {
    if (!trackingActive) return;
    // Regla crítica: Purchase / purchase nunca se dispara desde el frontend del chat
    if (gaName === 'purchase' || metaName === 'Purchase') return;
    if (typeof window.gtag === 'function' && gaName) {
      window.gtag('event', gaName, params);
    }
    if (typeof window.fbq === 'function' && metaName) {
      window.fbq('track', metaName, params);
    }
  }

  function initAnalyticsPixels(marketing) {
    if (!marketing || !marketing.trackingEnabled) return;
    const savedConsent = localStorage.getItem(CONSENT_KEY);
    if (marketing.consentRequired && savedConsent !== 'accepted') {
      if (!savedConsent) {
        document.getElementById('consentBanner').classList.remove('hidden');
      }
      return;
    }
    trackingActive = true;
    if (marketing.googleAnalyticsId) {
      const s = document.createElement('script');
      s.async = true;
      s.src = `https://www.googletagmanager.com/gtag/js?id=${encodeURIComponent(marketing.googleAnalyticsId)}`;
      document.head.appendChild(s);
      window.dataLayer = window.dataLayer || [];
      window.gtag = function () { window.dataLayer.push(arguments); };
      window.gtag('js', new Date());
      window.gtag('config', marketing.googleAnalyticsId);
    }
    if (marketing.metaPixelId) {
      !(function (f, b, e, v, n, t, s) {
        if (f.fbq) return;
        n = f.fbq = function () { n.callMethod ? n.callMethod.apply(n, arguments) : n.queue.push(arguments); };
        if (!f._fbq) f._fbq = n;
        n.push = n; n.loaded = !0; n.version = '2.0'; n.queue = [];
        t = b.createElement(e); t.async = !0; t.src = v;
        s = b.getElementsByTagName(e)[0]; s.parentNode.insertBefore(t, s);
      })(window, document, 'script', 'https://connect.facebook.net/en_US/fbevents.js');
      window.fbq('init', marketing.metaPixelId);
      window.fbq('track', 'PageView');
    }
    trackEvent('page_view', null, { page_location: window.location.href });
  }

  function renderProducts(filterText = '') {
    const grid = document.getElementById('productGrid');
    const q = filterText.trim().toLowerCase();
    const list = (storefront.products || []).filter((p) => {
      const catOk = selectedCategory === 'Todos' || (p.category || 'General') === selectedCategory;
      const qOk = !q || `${p.name} ${p.description} ${p.category}`.toLowerCase().includes(q);
      return catOk && qOk;
    });
    grid.innerHTML = '';
    if (!list.length) {
      grid.innerHTML = '<p>No encontramos productos con ese filtro.</p>';
      return;
    }
    trackEvent('view_item_list', 'ViewContent', { item_list_name: selectedCategory, items_count: list.length });
    list.forEach((p) => {
      const card = document.createElement('article');
      card.className = 'product-card';
      const imgUrl = (p.images && p.images[0]) || '';
      const attrs = p.verticalAttributes || {};
      const servings = attrs.servings ? `Porciones: ${attrs.servings}` : (p.dimensions || '');
      card.innerHTML = `
        <img src="${imgUrl}" alt="${p.name}">
        <div class="product-body">
          <strong>${p.name}</strong>
          <div class="product-price">${p.formattedPrice}</div>
          <div class="product-meta">${servings}</div>
          <p class="product-meta">${(p.description || '').slice(0, 120)}</p>
          <button type="button" class="btn btn-primary">Cotizar / Pedir</button>
        </div>
      `;
      card.querySelector('button').addEventListener('click', () => {
        trackEvent('view_item', 'ViewContent', { item_id: p.sku, item_name: p.name, value: p.salePrice });
        openChatWithPrompt(`Hola, me interesa ${p.name}`);
      });
      grid.appendChild(card);
    });
  }

  function appendChatMessage(role, text) {
    const box = document.getElementById('chatMessages');
    const div = document.createElement('div');
    div.className = `msg ${role === 'user' ? 'msg-user' : 'msg-bot'}`;
    div.textContent = text;
    box.appendChild(div);
    box.scrollTop = box.scrollHeight;
  }

  async function sendChatMessage(text) {
    if (!chatStarted) {
      chatStarted = true;
      trackEvent('chat_start', 'Contact', { tenant_id: tenantId });
    }
    appendChatMessage('user', text);
    try {
      const res = await fetch(`${apiBase}/api/v1/chat/message`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', 'X-Tenant-ID': tenantId, 'X-Session-ID': sessionId },
        body: JSON.stringify({ tenantId, sessionId, message: text, attribution })
      });
      const data = await res.json();
      appendChatMessage('bot', data.text || 'Gracias por escribirnos.');
      if (data.step === 'CONFIRM') {
        trackEvent('generate_lead', 'InitiateCheckout', { tenant_id: tenantId });
      }
      if (data.order && data.order.orderNumber) {
        trackEvent('order_created', 'Lead', { transaction_id: data.order.orderNumber, value: data.order.total });
      }
    } catch (err) {
      appendChatMessage('bot', 'No pudimos conectar con el asistente. Intenta de nuevo en unos segundos.');
    }
  }

  function openChatWithPrompt(prompt) {
    document.getElementById('chatDrawer').classList.remove('hidden');
    if (prompt) {
      sendChatMessage(prompt);
    }
  }

  async function bootstrap() {
    const res = await fetch(`${apiBase}/api/v1/public/tenants/${encodeURIComponent(tenantId)}/storefront`);
    if (!res.ok) {
      document.getElementById('brandName').textContent = 'Tienda no disponible';
      return;
    }
    storefront = await res.json();
    const t = storefront.tenant;
    document.title = `${t.name} — Pedidos en Línea`;
    document.getElementById('brandName').textContent = t.name;
    document.getElementById('heroTitle').textContent = t.name;
    document.getElementById('heroSubtitle').textContent = t.businessType || 'Pedidos en línea y atención inmediata.';
    document.getElementById('privacyBusinessName').textContent = t.name;
    document.getElementById('chatTitle').textContent = `Asistente ${t.name}`;
    document.getElementById('contactPhone').textContent = t.phoneContact || '';
    if (t.depositPercent > 0) {
      document.getElementById('faqDeposit').textContent =
        `Al confirmar tu pedido recibirás tu número de orden y un enlace directo a WhatsApp para confirmar el anticipo del ${t.depositPercent}%.`;
    }
    if (t.minLeadDays > 0) {
      document.getElementById('faqLeadTime').textContent =
        `Solicitamos al menos ${t.minLeadDays} día(s) de anticipación para garantizar disponibilidad.`;
    }

    const waUrl = t.whatsappDigits
      ? `https://wa.me/${t.whatsappDigits}?text=${encodeURIComponent(`Hola ${t.name}, vengo de su página web y quiero cotizar un pedido.`)}`
      : '#contacto';
    ['headerWaBtn', 'footerWaBtn'].forEach((id) => {
      const el = document.getElementById(id);
      el.href = waUrl;
      el.addEventListener('click', () => {
        trackEvent('click_whatsapp', 'Contact', { tenant_id: tenantId, utm_source: attribution.utmSource || 'direct' });
        fetch(`${apiBase}/api/v1/public/tenants/${encodeURIComponent(tenantId)}/attribution`, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ sessionId, ...attribution })
        }).catch(() => {});
      });
    });

    const categories = ['Todos', ...new Set((storefront.products || []).map((p) => p.category || 'General'))];
    const chips = document.getElementById('categoryChips');
    categories.forEach((cat) => {
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = `chip ${cat === selectedCategory ? 'active' : ''}`;
      btn.textContent = cat;
      btn.addEventListener('click', () => {
        selectedCategory = cat;
        chips.querySelectorAll('.chip').forEach((c) => c.classList.remove('active'));
        btn.classList.add('active');
        renderProducts(document.getElementById('searchInput').value);
      });
      chips.appendChild(btn);
    });

    const zonesGrid = document.getElementById('zonesGrid');
    (t.deliveryZones || []).forEach((z) => {
      const card = document.createElement('div');
      card.className = 'zone-card';
      const costText = Number(z.shippingCost) === 0 ? 'Sin costo' : `$${z.shippingCost} ${t.currency}`;
      card.innerHTML = `<strong>${z.zone}</strong><div class="product-meta">Envío: ${costText}</div>`;
      zonesGrid.appendChild(card);
    });

    renderProducts();
    initAnalyticsPixels(storefront.marketing);
    appendChatMessage('bot', `¡Hola! Soy el asistente de ${t.name}. ¿Qué producto o pedido te gustaría cotizar hoy?`);
  }

  document.getElementById('searchInput').addEventListener('input', (e) => {
    const val = e.target.value;
    if (val.trim().length >= 3) {
      trackEvent('search', 'Search', { search_term: val.trim() });
    }
    renderProducts(val);
  });
  document.getElementById('chatFab').addEventListener('click', () => {
    document.getElementById('chatDrawer').classList.toggle('hidden');
  });
  document.getElementById('chatClose').addEventListener('click', () => {
    document.getElementById('chatDrawer').classList.add('hidden');
  });
  document.getElementById('openChatHero').addEventListener('click', () => openChatWithPrompt(''));
  document.getElementById('openCustomOrderBtn').addEventListener('click', () => {
    openChatWithPrompt('Hola, quiero cotizar un pastel personalizado');
  });
  document.getElementById('chatForm').addEventListener('submit', (e) => {
    e.preventDefault();
    const input = document.getElementById('chatInput');
    const txt = input.value.trim();
    if (!txt) return;
    input.value = '';
    sendChatMessage(txt);
  });
  document.getElementById('acceptConsentBtn').addEventListener('click', () => {
    localStorage.setItem(CONSENT_KEY, 'accepted');
    document.getElementById('consentBanner').classList.add('hidden');
    if (storefront) initAnalyticsPixels(storefront.marketing);
  });
  document.getElementById('declineConsentBtn').addEventListener('click', () => {
    localStorage.setItem(CONSENT_KEY, 'declined');
    document.getElementById('consentBanner').classList.add('hidden');
  });

  bootstrap();
})();
