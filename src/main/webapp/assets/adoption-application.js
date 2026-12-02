(function () {
  'use strict';

  const params = new URLSearchParams(window.location.search);
  const rawId = params.get('listingId');
  const listingId = /^\d+$/.test(rawId || '') ? Number(rawId) : 0;
  const form = document.querySelector('main form');
  if (!form) return;
  const summary = document.getElementById('adoptionListingSummary');

  function escapeHtml(value) {
    return String(value == null ? '' : value).replace(/[&<>"']/g, function (character) {
      return ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[character];
    });
  }
  function contextPath() {
    const marker = window.location.pathname.indexOf('/stitch/');
    return marker >= 0 ? window.location.pathname.slice(0, marker) : '';
  }
  async function jsonRequest(path, options) {
    const response = await window.PawCareAuth.request(path, options || {});
    const body = await response.json().catch(function () { return {}; });
    if (!response.ok) throw new Error(body.message || body.detail || 'The adoption request could not be completed.');
    return body;
  }
  function message(element, text, error) {
    element.textContent = text;
    element.className = error ? 'font-body-sm text-error' : 'font-body-sm text-primary';
    element.setAttribute('role', error ? 'alert' : 'status');
  }
  function renderSummary(listing) {
    if (!summary) return;
    const image = summary.querySelector('img');
    if (image) {
      image.src = contextPath() + '/api/adoptions/' + encodeURIComponent(listingId) + '/photo';
      image.alt = 'Photo of ' + (listing.animalName || 'animal available for adoption');
    }
    const title = summary.querySelector('h3');
    if (title) title.textContent = listing.animalName || listing.title;
    const paragraphs = summary.querySelectorAll('p');
    if (paragraphs[0]) paragraphs[0].textContent = [listing.speciesCode, listing.breedCode, listing.sex].filter(Boolean).join(' • ');
    if (paragraphs[1]) paragraphs[1].textContent = listing.city || '';
    const fee = summary.querySelector('span');
    if (fee) fee.textContent = listing.status;
  }
  function renderRequests(requests, container) {
    const matching = requests.filter(function (request) { return Number(request.listingId) === listingId; });
    if (!matching.length) {
      container.innerHTML = '<p class="font-body-sm text-body-sm text-on-surface-variant">No requests for this listing.</p>';
      return;
    }
    container.innerHTML = matching.map(function (request) {
      const cancel = request.status === 'PENDING' ? '<button type="button" class="rounded-full bg-surface-container-high px-4 py-2 font-label-md text-label-md" data-cancel-request="' + escapeHtml(request.id) + '">Cancel request</button>' : '';
      return '<div class="rounded-DEFAULT bg-surface-container-low p-space-sm space-y-space-xs"><p class="font-label-md text-label-md font-bold">' + escapeHtml(request.status) + '</p><p class="font-body-sm text-body-sm text-on-surface-variant">' + escapeHtml(request.motivationMessage) + '</p>' + cancel + '</div>';
    }).join('');
  }

  form.innerHTML = '<section class="bg-surface-container-lowest rounded-DEFAULT p-5 shadow-sm flex flex-col gap-4">' +
    '<div class="flex items-center gap-2"><span class="w-8 h-8 rounded-full bg-surface-container-high flex items-center justify-center text-primary"><span translate="no" class="material-symbols-outlined text-[18px]">edit_note</span></span><h2 class="font-headline-sm text-headline-sm text-on-surface">Your adoption request</h2></div>' +
    '<label class="font-label-md text-label-md text-on-surface" for="adoptionMotivation">Why would you like to adopt this animal?</label>' +
    '<textarea id="adoptionMotivation" required maxlength="2000" rows="5" class="w-full px-space-md py-3 rounded-DEFAULT bg-surface-container-low text-on-surface font-body-md focus:bg-surface-container-lowest focus:outline-none focus:ring-2 focus:ring-primary" placeholder="Share your message with the listing owner."></textarea>' +
    '<p id="adoptionFeedback" class="font-body-sm text-on-surface-variant" role="status"></p>' +
    '<button id="submitAdoptionRequest" class="w-full py-4 rounded-full bg-primary-container text-on-primary font-headline-sm text-headline-sm flex items-center justify-center gap-2 shadow-md" type="submit">Submit adoption request</button></section>' +
    '<section class="bg-surface-container-lowest rounded-DEFAULT p-5 shadow-sm flex flex-col gap-3"><h2 class="font-headline-sm text-headline-sm text-on-surface">Your requests for this listing</h2><div id="myAdoptionRequests" class="space-y-space-sm"><p class="font-body-sm text-on-surface-variant">Loading requests…</p></div></section>';

  const pageContent = document.querySelector('main > div');
  if (pageContent && pageContent.children[1]) pageContent.children[1].remove(); // The prototype's unrelated three-step status.
  const intro = pageContent && pageContent.children[0];
  if (intro) {
    const badge = Array.from(intro.querySelectorAll('span')).find(function (node) { return node.textContent.includes('Application #'); });
    if (badge) badge.remove();
    const backLabel = intro.querySelector('button span:last-child');
    if (backLabel) backLabel.textContent = 'Back';
  }

  const feedback = form.querySelector('#adoptionFeedback');
  const requestsPanel = form.querySelector('#myAdoptionRequests');
  form.addEventListener('submit', async function (event) {
    event.preventDefault();
    if (!listingId) { message(feedback, 'Open this screen from an approved adoption listing. No request was sent.', true); return; }
    const button = form.querySelector('#submitAdoptionRequest');
    button.disabled = true;
    button.textContent = 'Submitting…';
    try {
      await jsonRequest('/api/adoptions/' + encodeURIComponent(listingId) + '/requests', {
        method: 'POST', headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
        body: JSON.stringify({ motivationMessage: form.querySelector('#adoptionMotivation').value.trim() })
      });
      form.querySelector('#adoptionMotivation').value = '';
      message(feedback, 'Your request was submitted and is awaiting the listing owner.', false);
      await loadRequests();
    } catch (error) {
      message(feedback, error.message, true);
    } finally {
      button.disabled = false;
      button.textContent = 'Submit adoption request';
    }
  });
  async function loadRequests() {
    try { renderRequests(await jsonRequest('/api/adoptions/requests/mine', { headers: { Accept: 'application/json' } }), requestsPanel); }
    catch (error) { message(requestsPanel, error.message, true); }
  }
  requestsPanel.addEventListener('click', async function (event) {
    const button = event.target.closest('[data-cancel-request]');
    if (!button || !window.confirm('Cancel this pending adoption request?')) return;
    button.disabled = true;
    try {
      await jsonRequest('/api/adoption-requests/' + encodeURIComponent(button.dataset.cancelRequest) + '/cancel', { method: 'PATCH', headers: { Accept: 'application/json' } });
      await loadRequests();
    } catch (error) { button.disabled = false; message(requestsPanel, error.message, true); }
  });

  if (!listingId) {
    message(feedback, 'Choose an approved listing before applying. No request was sent.', true);
    message(requestsPanel, 'Request history for the selected listing will appear here.', false);
  } else {
    window.PawCareAuth.request('/api/adoptions/' + encodeURIComponent(listingId), { headers: { Accept: 'application/json' } })
      .then(async function (response) {
        const listing = await response.json().catch(function () { return {}; });
        if (!response.ok) throw new Error(listing.message || listing.detail || 'This adoption listing is not available.');
        renderSummary(listing);
      }).catch(function (error) { message(feedback, error.message, true); form.querySelector('#submitAdoptionRequest').disabled = true; });
    loadRequests();
  }
})();
