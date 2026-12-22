/* global chrome */
// O ícone da extensão abre o painel lateral (a interface toda fica em panel/).
function panelOnClick() {
  chrome.sidePanel.setPanelBehavior({ openPanelOnActionClick: true }).catch(() => {});
}
chrome.runtime.onInstalled.addListener(panelOnClick);
chrome.runtime.onStartup.addListener(panelOnClick);

// Conferência automática de preços: o alarme diário abre a página de lote em segundo plano.
const ALARM = 'grupix-price-check';
const LOCK_MAX_MS = 3 * 60 * 60 * 1000;

chrome.alarms.onAlarm.addListener(async (alarm) => {
  if (alarm.name !== ALARM) return;
  const { extensionToken, priceAuto, priceRunActive } = await chrome.storage.local.get(['extensionToken', 'priceAuto', 'priceRunActive']);
  if (!priceAuto?.enabled) {
    await chrome.alarms.clear(ALARM);
    return;
  }
  if (!extensionToken) return; // desconectada: não abre nada
  if (priceRunActive && Date.now() - priceRunActive < LOCK_MAX_MS) return; // já está rodando
  await chrome.tabs.create({ url: chrome.runtime.getURL('batch/batch.html?auto=1'), active: false });
});
