(function () {
  'use strict';

  const marker = window.location.pathname.indexOf('/stitch/');
  const contextPath = marker >= 0 ? window.location.pathname.slice(0, marker) : '';
  const container = Array.from(document.querySelectorAll('main div')).find(function (element) {
    return element.classList.contains('max-w-[1280px]') && element.querySelector('#stepperContainer');
  });
  if (!container) return;

  const prototypeBanner = document.querySelector('main .bg-secondary-container\\/15');
  if (prototypeBanner) prototypeBanner.hidden = true;
  const stepper = document.getElementById('stepperContainer');
  if (stepper) stepper.closest('.w-full.bg-surface-container-lowest').hidden = true;
  const demoFlow = Array.from(container.children).find(function (element) {
    return element.classList.contains('grid') && element.classList.contains('lg:grid-cols-12');
  });
  if (demoFlow) demoFlow.hidden = true;
  const prototypeClinic = container.querySelector('h1')?.closest('.relative.bg-surface-container-lowest');
  if (prototypeClinic) prototypeClinic.hidden = true;
  const breadcrumb = container.querySelector('nav')?.closest('div.flex.flex-wrap.items-center.justify-between');
  if (breadcrumb) breadcrumb.hidden = true;

  const panel = document.createElement('section');
  panel.className = 'bg-surface-container-lowest rounded-DEFAULT p-space-lg sm:p-space-xl shadow-sm flex flex-col gap-space-md';
  panel.innerHTML = '<div><h2 class="font-headline-md text-headline-md text-on-surface">Request an appointment</h2>' +
    '<p class="font-body-md text-body-md text-on-surface-variant">Choose one of your active animals and an available veterinarian. Your request will remain pending until reviewed.</p></div>' +
    '<div class="grid grid-cols-1 md:grid-cols-2 gap-space-md">' +
    '<label class="flex flex-col gap-2 font-label-md text-label-md text-on-surface">Animal<select id="booking-animal" required class="bg-surface-container-low p-3 rounded-xl"></select></label>' +
    '<label class="flex flex-col gap-2 font-label-md text-label-md text-on-surface">Available veterinarian<select id="booking-vet" required class="bg-surface-container-low p-3 rounded-xl"></select></label>' +
    '<label class="flex flex-col gap-2 font-label-md text-label-md text-on-surface">Date and time<input id="booking-time" type="datetime-local" required class="bg-surface-container-low p-3 rounded-xl"></label>' +
    '<label class="flex flex-col gap-2 font-label-md text-label-md text-on-surface md:col-span-2">Reason<textarea id="booking-reason" required maxlength="255" rows="3" class="bg-surface-container-low p-3 rounded-xl" placeholder="Briefly describe the reason for the visit"></textarea></label></div>' +
    '<p id="booking-status" class="font-body-sm text-on-surface-variant" role="status"></p>' +
    '<button id="booking-submit" type="button" class="inline-flex items-center justify-center bg-primary text-on-primary px-space-lg py-space-sm rounded-full font-label-lg text-label-lg">Send appointment request</button>';
  const stepperSection = stepper && stepper.closest('.w-full.bg-surface-container-lowest');
  if (stepperSection) container.insertBefore(panel, stepperSection);
  else container.appendChild(panel);
  Array.from(container.children).forEach(function (child) {
    if (child !== panel) child.style.setProperty('display', 'none', 'important');
  });

  const animalSelect = panel.querySelector('#booking-animal');
  const vetSelect = panel.querySelector('#booking-vet');
  const timeInput = panel.querySelector('#booking-time');
  const status = panel.querySelector('#booking-status');
  const submit = panel.querySelector('#booking-submit');
  const minDate = new Date(Date.now() + 60_000);
  timeInput.min = new Date(minDate.getTime() - minDate.getTimezoneOffset() * 60_000).toISOString().slice(0, 16);

  function option(value, label) {
    const item = document.createElement('option'); item.value = value; item.textContent = label; return item;
  }
  async function loadOptions() {
    animalSelect.replaceChildren(option('', 'Loading your animals…'));
    vetSelect.replaceChildren(option('', 'Loading available veterinarians…'));
    try {
      const responses = await Promise.all([
        window.PawCareAuth.request('/api/animals', { headers: { Accept: 'application/json' } }),
        fetch(contextPath + '/api/veterinarians/available', { headers: { Accept: 'application/json' } })
      ]);
      const [animalResponse, vetResponse] = responses;
      if (!animalResponse.ok || !vetResponse.ok) throw new Error('Could not load appointment options. Please try again.');
      const [animals, vets] = await Promise.all([animalResponse.json(), vetResponse.json()]);
      animalSelect.replaceChildren(option('', animals.length ? 'Select an animal' : 'No animals available'));
      animals.forEach(function (animal) { if (animal.active) animalSelect.appendChild(option(animal.id, animal.name)); });
      vetSelect.replaceChildren(option('', vets.length ? 'Select a veterinarian' : 'No veterinarians available'));
      vets.forEach(function (vet) {
        const clinic = vet.clinicAddress ? ' — ' + vet.clinicAddress : '';
        vetSelect.appendChild(option(vet.id, vet.specialty + clinic));
      });
      if (!animals.length) status.textContent = 'Add an active animal to your account before requesting an appointment.';
      else if (!vets.length) status.textContent = 'No veterinarians are currently available.';
      else status.textContent = '';
    } catch (error) {
      animalSelect.replaceChildren(option('', 'Unavailable'));
      vetSelect.replaceChildren(option('', 'Unavailable'));
      status.textContent = error.message || 'Appointment options could not be loaded.';
      status.setAttribute('role', 'alert');
    }
  }
  function escapeXml(value) {
    return String(value).replace(/[&<>"']/g, function (ch) {
      return ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&apos;' })[ch];
    });
  }
  async function submitRequest() {
    if (!animalSelect.value || !vetSelect.value || !timeInput.value || !panel.querySelector('#booking-reason').value.trim()) {
      status.textContent = 'Complete all fields before submitting.'; status.setAttribute('role', 'alert'); return;
    }
    submit.disabled = true; status.textContent = 'Submitting your request…'; status.setAttribute('role', 'status');
    const scheduled = timeInput.value.length === 16 ? timeInput.value + ':00' : timeInput.value;
    const reason = panel.querySelector('#booking-reason').value.trim();
    const body = '<soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/"><soap:Body>' +
      '<requestAppointment xmlns="http://soap.pawcare.com/"><animalId>' + escapeXml(animalSelect.value) +
      '</animalId><veterinarianId>' + escapeXml(vetSelect.value) + '</veterinarianId><scheduledAt>' +
      escapeXml(scheduled) + '</scheduledAt><reason>' + escapeXml(reason) +
      '</reason></requestAppointment></soap:Body></soap:Envelope>';
    try {
      const response = await fetch(contextPath + '/ws/appointments', {
        method: 'POST',
        headers: { 'Content-Type': 'text/xml; charset=UTF-8', Accept: 'text/xml', Authorization: 'Bearer ' + window.PawCareAuth.getToken() },
        body: body
      });
      const xmlText = await response.text();
      const xml = new DOMParser().parseFromString(xmlText, 'text/xml');
      if (!response.ok || xml.querySelector('parsererror') || xml.getElementsByTagNameNS('*', 'Fault').length) {
        const fault = xml.getElementsByTagNameNS('*', 'faultstring')[0] || xml.getElementsByTagNameNS('*', 'Text')[0];
        throw new Error(fault ? fault.textContent : 'The appointment request was not accepted.');
      }
      const idNode = xml.getElementsByTagNameNS('*', 'id')[0];
      const stateNode = xml.getElementsByTagNameNS('*', 'status')[0];
      if (!idNode || !stateNode || stateNode.textContent.trim() !== 'PENDING') throw new Error('The server response did not confirm a pending appointment.');
      status.textContent = 'Request #' + idNode.textContent.trim() + ' was submitted and is pending veterinarian review.';
      status.className = 'font-body-sm text-primary';
    } catch (error) {
      status.textContent = error.message || 'Appointment request failed. Please try again.';
      status.setAttribute('role', 'alert');
      submit.disabled = false;
    }
  }
  submit.addEventListener('click', submitRequest);
  document.addEventListener('DOMContentLoaded', loadOptions, { once: true });
})();
