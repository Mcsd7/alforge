// ALFORGE — site de lançamento
(function () {
  'use strict';
  var reduzido = window.matchMedia('(prefers-reduced-motion: reduce)').matches;

  /* Revelar seções ao rolar */
  var alvos = document.querySelectorAll('.revelar');
  if (reduzido || !('IntersectionObserver' in window)) {
    alvos.forEach(function (el) { el.classList.add('visivel'); });
  } else {
    var obs = new IntersectionObserver(function (entradas) {
      entradas.forEach(function (e) {
        if (e.isIntersecting) { e.target.classList.add('visivel'); obs.unobserve(e.target); }
      });
    }, { threshold: 0.12, rootMargin: '0px 0px -40px 0px' });
    alvos.forEach(function (el) { obs.observe(el); });
  }

  /* Video do hero: respeita movimento reduzido */
  var video = document.querySelector('.fone-video video');
  if (video && reduzido) { video.removeAttribute('autoplay'); video.pause(); }

  /* Contador de downloads: soma download_count dos APKs nas releases.
     Nunca some: o HTML ja mostra o ultimo valor conhecido (embutido);
     o JS mostra o maior entre embutido/localStorage e atualiza via API.
     Se a API falhar (rate limit etc.), fica o ultimo numero salvo. */
  var blocos = document.querySelectorAll('[data-downloads]');
  if (blocos.length) {
    var EMBUTIDO = 1202;
    var atual = EMBUTIDO;
    var mostrar = function (total) {
      if (typeof total !== 'number' || !isFinite(total) || total <= 0) { return; }
      atual = Math.max(atual, total);
      var texto = atual.toLocaleString('pt-BR');
      blocos.forEach(function (bloco) {
        var num = bloco.querySelector('[data-downloads-num]');
        if (num) { num.textContent = texto; }
        bloco.hidden = false;
      });
    };
    var cache = null;
    try { cache = localStorage.getItem('alforge-downloads'); } catch (e) { /* sem cache */ }
    if (cache !== null && /^\d+$/.test(cache)) { mostrar(parseInt(cache, 10)); }
    mostrar(atual);
    if (window.fetch) {
      fetch('https://api.github.com/repos/Mcsd7/alforge/releases?per_page=100', {
        headers: { 'Accept': 'application/vnd.github+json' }
      }).then(function (resp) {
        if (!resp.ok) { throw new Error('github ' + resp.status); }
        return resp.json();
      }).then(function (releases) {
        if (!Array.isArray(releases)) { throw new Error('resposta invalida'); }
        var total = 0;
        releases.forEach(function (release) {
          (release.assets || []).forEach(function (asset) {
            if (/\.apk$/i.test(asset.name || '') &&
                typeof asset.download_count === 'number' && isFinite(asset.download_count)) {
              total += asset.download_count;
            }
          });
        });
        if (total > 0) {
          try { localStorage.setItem('alforge-downloads', String(Math.max(total, atual))); } catch (e) { /* sem cache */ }
          mostrar(total);
        }
      }).catch(function () { /* API falhou: mantem o ultimo numero mostrado */ });
    }
  }
})();
