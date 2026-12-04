/**
 * Identity and access module: users, groups, tenants, authorities, captcha and OAuth2.
 */
@org.springframework.modulith.ApplicationModule(
        displayName = "Security",
        allowedDependencies = {"commons", "relational::menus"}
)
package com.plate.boot.security;
