const mysql = require('mysql2/promise');

let pool = null;

async function getPool() {
  if (!pool) {
    pool = await mysql.createPool({
      host:     process.env.DB_HOST,
      port:     parseInt(process.env.DB_PORT) || 3306,
      database: process.env.DB_NAME,
      user:     process.env.DB_USER,
      password: process.env.DB_PASSWORD,
      waitForConnections: true,
      connectionLimit:    10,
    });
    console.log('Database connected successfully');
  }
  return pool;
}

module.exports = { getPool };
