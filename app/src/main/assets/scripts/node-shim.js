// Preloaded into every Node.js process (NODE_OPTIONS). Android denies the netlink call behind
// os.networkInterfaces() to normal apps, which makes VS Code server code paths throw.
const os = require('os');
const original = os.networkInterfaces;
os.networkInterfaces = function () {
  try {
    return original.call(os);
  } catch (e) {
    return {
      lo: [{
        address: '127.0.0.1', netmask: '255.0.0.0', family: 'IPv4',
        mac: '00:00:00:00:00:00', internal: true, cidr: '127.0.0.1/8'
      }]
    };
  }
};
