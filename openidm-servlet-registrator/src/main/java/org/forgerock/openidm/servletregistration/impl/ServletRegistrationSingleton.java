/*
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS HEADER.
 *
 * Copyright 2012-2015 ForgeRock AS. All Rights Reserved
 * Portions Copyright 2018-2026 Wren Security.
 *
 * The contents of this file are subject to the terms
 * of the Common Development and Distribution License
 * (the License). You may not use this file except in
 * compliance with the License.
 *
 * You can obtain a copy of the License at
 * http://forgerock.org/license/CDDLv1.0.html
 * See the License for the specific language governing
 * permission and limitations under the License.
 *
 * When distributing Covered Code, include this CDDL
 * Header Notice in each file and include the License file
 * at http://forgerock.org/license/CDDLv1.0.html
 * If applicable, add the following below the CDDL Header,
 * with the fields enclosed by brackets [] replaced by
 * your own identifying information:
 * "Portions Copyrighted [year] [name of copyright owner]"
 */
package org.forgerock.openidm.servletregistration.impl;

import static org.forgerock.json.JsonValueFunctions.listOf;
import static org.forgerock.json.JsonValueFunctions.url;

import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Dictionary;
import java.util.HashMap;
import java.util.Hashtable;
import java.util.List;
import java.util.Map;

import jakarta.servlet.Filter;
import jakarta.servlet.Servlet;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;

import org.apache.commons.lang3.StringUtils;
import org.forgerock.json.JsonValue;
import org.forgerock.json.JsonValueException;
import org.forgerock.openidm.servletregistration.RegisteredFilter;
import org.forgerock.openidm.servletregistration.ServletFilterRegistrator;
import org.forgerock.openidm.servletregistration.ServletRegistration;
import org.forgerock.util.Function;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceRegistration;
import org.osgi.service.component.ComponentContext;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.ConfigurationPolicy;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.http.whiteboard.HttpWhiteboardConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Takes configuration to register and de-register configured servlet filters,
 * with support to load the filter or supporting classes off a defined class path
 *
 */

@Component(
        name = "org.forgerock.openidm.servletfilter.registrator",
        immediate = true,
//        configurationFactory=true,
        configurationPolicy = ConfigurationPolicy.IGNORE)
public class ServletRegistrationSingleton implements ServletRegistration {

    private static final Logger logger = LoggerFactory.getLogger(ServletRegistrationSingleton.class);

    private static final String[] DEFAULT_SERVLET_NAME = new String[] { "OpenIDM REST" };

    private static final String[] DEFAULT_SERVLET_URL_PATTERNS = new String[] { "/openidm/*", "/selfservice/*" };

    // Context of this scr component
    private BundleContext bundleContext;

    private List<RegisteredFilterImpl> filters = new ArrayList<RegisteredFilterImpl>();

    /** Tracks OSGi Whiteboard servlet registrations for unregistration. */
    private Map<Servlet, ServiceRegistration<Servlet>> servletRegistrations = new HashMap<>();

    /** Tracks OSGi Whiteboard filter registrations for unregistration. */
    private Map<Filter, ServiceRegistration<Filter>> filterRegistrations = new HashMap<>();

    /** Tracks class loaders of registered filters, closed when the filter is unregistered. */
    private Map<Filter, URLClassLoader> filterClassLoaders = new HashMap<>();

    private final static Object registrationLock = new Object();

    /**
     * Initialises the ComponentContext.
     *
     * @param context The ComponentContext.
     */
    @Activate
    public void activate(ComponentContext context) {
        bundleContext = context.getBundleContext();
    }

    /**
     * Nullifies the ComponentContext member variable.
     *
     * @param context The ComponentContext.
     */
    @Deactivate
    public void deactivate(ComponentContext context) {
        bundleContext = null;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @SuppressWarnings("rawtypes")
    public void registerServlet(String alias, Servlet servlet, Dictionary initParams) throws ServletException {
        Dictionary<String, Object> whiteboardProps = new Hashtable<>();
        String pattern = alias.endsWith("/*") ? alias : alias + "/*";
        whiteboardProps.put("osgi.http.whiteboard.servlet.pattern", pattern);
        whiteboardProps.put("osgi.http.whiteboard.servlet.name", servlet.getClass().getName() + "-" + alias);
        ServiceRegistration<Servlet> registration = bundleContext.registerService(
                Servlet.class, servlet, whiteboardProps);
        servletRegistrations.put(servlet, registration);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void unregisterServlet(Servlet servlet) {
        ServiceRegistration<Servlet> registration = servletRegistrations.remove(servlet);
        if (registration != null) {
            registration.unregister();
        }
    }
    /**
     * {@inheritDoc}
     */
    @Override
    public RegisteredFilter registerFilter(JsonValue config) throws Exception {
        synchronized (registrationLock) {
            RegisteredFilterImpl newFilter = new RegisteredFilterImpl(config);
            // Unregister existing filters if necessary
            for (RegisteredFilter regFilter : filters) {
                unregisterFilterWithWebContainer(regFilter.getFilter());
            }
            // Add new filter
            filters.add(newFilter);
            // Sort the filters
            Collections.sort(filters);
            // Register all filters
            Exception failedRegistrationException = null;
            for (RegisteredFilterImpl regFilter : filters) {
                try {
                    regFilter.setFilter(registerFilterWithWebContainer(regFilter.getConfig()));
                } catch (Exception e) {
                    logger.error("Error registering filter {}", config);
                    if (regFilter.equals(newFilter)) {
                        failedRegistrationException = e;
                    }
                }
            }
            // Throw the exception if the new filter failed to register
            if (failedRegistrationException != null) {
                filters.remove(newFilter);
                throw failedRegistrationException;
            }
            logger.info("Successfully registered servlet filter {}", config);
            // Register ServletFilterRegistrator service
            registerFilterService(newFilter.getConfig());
            return newFilter;
        }
    }

    /**
     * Registers a servlet filter configuration
     * @param config the filter configuration
     * @return the registered Filter
     * @throws Exception
     */
    private Filter registerFilterWithWebContainer(JsonValue config) throws Exception {
        // Get required info from config
        String filterClass = config.get(SERVLET_FILTER_CLASS).required().asString();
        logger.info("Using filter class: {}", filterClass);
        List<URL> urls = config.get(SERVLET_FILTER_CLASS_PATH_URLS).as(listOf(
                new Function<JsonValue, URL, JsonValueException>() {
                    @Override
                    public URL apply(JsonValue jsonValue) throws JsonValueException {
                        return jsonValue.as(url());
                    }
                }));
        logger.info("Added URLs { {} })) to filter classpath", StringUtils.join(urls, ", "));

        Map<String, Object> preInvokeReqAttributes = config.get(SERVLET_FILTER_PRE_INVOKE_ATTRIBUTES).asMap();

        // Servlet names this filter should apply to, e.g. one could also add "OpenIDM Web"
        List<String> servletNames = config.get(SERVLET_FILTER_SERVLET_NAMES)
                .defaultTo(Arrays.asList(DEFAULT_SERVLET_NAME))
                .asList(String.class);

        // URL patterns to apply the filter to, e.g. one could also add "/openidmui/*");
        List<String> urlPatterns = config.get(SERVLET_FILTER_URL_PATTERNS)
                .defaultTo(Arrays.asList(DEFAULT_SERVLET_URL_PATTERNS))
                .asList(String.class);

        // Filter init params, a string to string map
        JsonValue rawInitParams = config.get("initParams");
        Map<String, String> initParams = new HashMap<>();
        for (String initParamKey : rawInitParams.keys()) {
            initParams.put(initParamKey, rawInitParams.get(initParamKey).asString());
        }

        // Create a classloader and dynamically create the requested filter
        Filter filter = null;
        URLClassLoader filterCL = null;
        ClassLoader origCL = Thread.currentThread().getContextClassLoader();
        try {
            filterCL = new URLClassLoader(urls.toArray(new URL[0]), this.getClass().getClassLoader());
            Thread.currentThread().setContextClassLoader(filterCL);
            filter = (Filter)(Class.forName(filterClass, true, filterCL).newInstance());
        } catch (Exception ex) {
            logger.warn("Configured class {} failed to load from configured class path URLs {}", filterClass, urls, ex);
            closeClassLoader(filterCL);
            throw ex;
        } finally {
            Thread.currentThread().setContextClassLoader(origCL);
        }

        // Create filter
        Filter proxiedFilter = (Filter) Proxy.newProxyInstance(
                filter.getClass().getClassLoader(),
                new Class<?>[] { Filter.class },
                new FilterProxy(filter, filterCL, preInvokeReqAttributes));

        // Register filter via OSGi HTTP Whiteboard
        Dictionary<String, Object> whiteboardProps = new Hashtable<>();
        whiteboardProps.put("osgi.http.whiteboard.filter.pattern", urlPatterns.toArray(new String[urlPatterns.size()]));
        whiteboardProps.put("osgi.http.whiteboard.filter.name", filterClass);
        whiteboardProps.put("osgi.http.whiteboard.filter.dispatcher",
                new String[] { "REQUEST", "FORWARD", "INCLUDE", "ERROR" });
        // Pass init params as filter.init.* properties for the whiteboard
        for (Map.Entry<String, String> entry : initParams.entrySet()) {
            whiteboardProps.put(HttpWhiteboardConstants.HTTP_WHITEBOARD_FILTER_INIT_PARAM_PREFIX
                    + entry.getKey(), entry.getValue());
        }
        ServiceRegistration<Filter> registration = bundleContext.registerService(
                Filter.class, proxiedFilter, whiteboardProps);
        filterRegistrations.put(proxiedFilter, registration);
        filterClassLoaders.put(proxiedFilter, filterCL);
        return proxiedFilter;
    }

    private void registerFilterService(JsonValue config) {
        // Register ServletFilterRegistrator service
        ServletFilterRegistrator servletFilterRegistrator = new ServletFilterRegistratorSvc(config);
        bundleContext.registerService(ServletFilterRegistrator.class.getName(), servletFilterRegistrator, null);
    }

    @Override
    public void unregisterFilter(RegisteredFilter filter) throws Exception {
        synchronized (registrationLock) {
            unregisterFilterWithWebContainer(filter.getFilter());
            filters.remove(filter);
            logger.info("Successfully unregistered servlet filter {}", filter);
        }
    }

    public void unregisterFilterWithWebContainer(Filter filter) {
        ServiceRegistration<Filter> registration = filterRegistrations.remove(filter);
        if (registration != null) {
            registration.unregister();
        }
        closeClassLoader(filterClassLoaders.remove(filter));
    }

    private static void closeClassLoader(URLClassLoader classLoader) {
        if (classLoader == null) {
            return;
        }
        try {
            classLoader.close();
        } catch (IOException e) {
            logger.warn("Failed to close servlet filter class loader", e);
        }
    }

    /**
     * Wraps Filter to set the thread context classloader
     */
    private static class FilterProxy implements InvocationHandler {
        Filter filter;
        ClassLoader threadCtxClassloader;
        Map<String, Object> preInvokeReqAttributes;
        /**
         * Sets the thread context for a filter invocation to the desired value
         * @param filter filter to wrap
         * @param threadCtxClassloader classloader to set as thread context classloader
         * @param preInvokeReqAttributes request attributes to set before the filter doFilter is invoked
         */
        public FilterProxy(Filter filter, ClassLoader threadCtxClassloader,
                Map<String, Object> preInvokeReqAttributes) {
            this.filter = filter;
            this.threadCtxClassloader = threadCtxClassloader;
            this.preInvokeReqAttributes = preInvokeReqAttributes;
        }

        @Override
        public Object invoke(Object proxy, Method m, Object[] args) throws Throwable {
            ClassLoader origCL = Thread.currentThread().getContextClassLoader();
            try {
                Thread.currentThread().setContextClassLoader(threadCtxClassloader);
                if (preInvokeReqAttributes != null) {
                    if (m.getName().equals("doFilter") && args != null && args.length == 3 && args[0] instanceof ServletRequest) {
                        ServletRequest request = (ServletRequest) args[0];
                        for (Map.Entry<String, Object> entry : preInvokeReqAttributes.entrySet()) {
                            logger.trace("Adding attribute to doFilter request {}", entry);
                            request.setAttribute(entry.getKey(), entry.getValue());
                        }
                    }
                }
                // need to compare proxy objects equality to the first argument,
                // otherwise it would compare the filter to the first argument
                if (m.getName().equals("equals") && args != null && args.length == 1) {
                    return proxy == args[0];
                }
                return m.invoke(filter, args);
            } catch (InvocationTargetException e) {
                logger.debug("Filter invocation InvocationTargetException", e.getTargetException());
                throw e.getTargetException();
            } catch (Exception e) {
                logger.debug("Filter invocation Exception", e);
                throw e;
            } finally {
                Thread.currentThread().setContextClassLoader(origCL);
            }
        }
    }
}
