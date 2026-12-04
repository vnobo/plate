/**
 * Menu management API. Exposed as a named interface because the security module listens to
 * {@link com.plate.boot.relational.menus.MenuEvent} to revoke authorities when menus are removed.
 */
@org.springframework.modulith.NamedInterface("menus")
package com.plate.boot.relational.menus;
