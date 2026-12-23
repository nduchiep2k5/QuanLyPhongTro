const roomLocation = document.querySelector('[data-room-location]');

if (roomLocation) {
  const picker = roomLocation.querySelector('[data-room-map-picker]');
  const mapElement = roomLocation.querySelector('[data-room-map]');
  const status = roomLocation.querySelector('[data-room-map-status]');
  const latitude = roomLocation.querySelector('[name="latitude"]');
  const longitude = roomLocation.querySelector('[name="longitude"]');
  let map;
  let marker;

  function enteredPosition() {
    if (!latitude.value || !longitude.value || !latitude.validity.valid || !longitude.validity.valid) {
      return null;
    }
    return [latitude.valueAsNumber, longitude.valueAsNumber];
  }

  function showEnteredPosition() {
    if (!map || !picker.open) return;
    const position = enteredPosition();
    if (!position) {
      marker.remove();
      return;
    }
    marker.setLatLng(position).addTo(map);
    map.setView(position, Math.max(map.getZoom(), 16), {animate: false});
  }

  function selectPosition(position) {
    const point = position.wrap();
    latitude.value = point.lat.toFixed(6);
    longitude.value = point.lng.toFixed(6);
    marker.setLatLng([latitude.valueAsNumber, longitude.valueAsNumber]).addTo(map);
    status.textContent = `Đã điền vĩ độ ${latitude.value} và kinh độ ${longitude.value}.`;
  }

  picker.addEventListener('toggle', () => {
    if (!picker.open) return;
    const leaflet = window.L;
    if (!leaflet) {
      status.textContent = 'Không tải được bản đồ. Bạn có thể nhập tọa độ bên dưới.';
      return;
    }
    if (!map) {
      const position = enteredPosition();
      mapElement.hidden = false;
      map = leaflet.map(mapElement, {scrollWheelZoom: false})
        .setView(position ?? [16.4, 107.9], position ? 16 : 5);
      marker = leaflet.marker([0, 0], {draggable: true, alt: 'Vị trí phòng đã chọn'});
      marker.on('dragend', () => selectPosition(marker.getLatLng()));
      map.on('click', event => selectPosition(event.latlng));
      leaflet.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
        maxZoom: 19,
        referrerPolicy: 'strict-origin-when-cross-origin',
        attribution: '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors'
      }).on('tileerror', () => {
        status.textContent = 'Một phần bản đồ chưa tải được. Bạn có thể nhập tọa độ bên dưới.';
      }).addTo(map);
    } else {
      map.invalidateSize({pan: false});
    }
    showEnteredPosition();
  });
  latitude.addEventListener('change', showEnteredPosition);
  longitude.addEventListener('change', showEnteredPosition);
  picker.hidden = false;
}
