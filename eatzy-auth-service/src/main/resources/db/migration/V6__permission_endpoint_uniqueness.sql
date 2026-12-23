CREATE UNIQUE INDEX uk_permission_endpoint ON permissions (api_path,method,module);
