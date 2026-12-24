/**
 *
 */
package com.strandls.species;

import com.strandls.activity.controller.ActivityServiceApi;
import com.strandls.dataTable.controllers.DataTableServiceApi;
import com.strandls.file.api.UploadApi;
import com.strandls.observation.controller.ObservationServiceApi;
import com.strandls.resource.controllers.ResourceServicesApi;
import com.strandls.taxonomy.controllers.CommonNameServicesApi;
import com.strandls.taxonomy.controllers.TaxonomyPermissionServiceApi;
import com.strandls.taxonomy.controllers.TaxonomyServicesApi;
import com.strandls.taxonomy.controllers.TaxonomyTreeServicesApi;
import com.strandls.traits.controller.TraitsServiceApi;
import com.strandls.user.controller.UserServiceApi;
import com.strandls.userGroup.controller.UserGroupServiceApi;

import jakarta.ws.rs.core.HttpHeaders;
import com.strandls.utility.controller.UtilityServiceApi;

/**
 * @author Abhishek Rudra
 *
 *
 */
public class Headers {

	public UserGroupServiceApi addUserGroupHeader(UserGroupServiceApi ugService, String authHeader) {
		ugService.getApiClient().addDefaultHeader(HttpHeaders.AUTHORIZATION, authHeader);
		return ugService;
	}

	public TraitsServiceApi addTraitsHeader(TraitsServiceApi traitsService, String authHeader) {
		traitsService.getApiClient().addDefaultHeader(HttpHeaders.AUTHORIZATION, authHeader);
		return traitsService;
	}

	public UploadApi addFileUploadHeader(UploadApi uploadService, String authHeader) {
		uploadService.getApiClient().addDefaultHeader(HttpHeaders.AUTHORIZATION, authHeader);
		return uploadService;
	}

	public ResourceServicesApi addResourceHeaders(ResourceServicesApi resourceService, String authHeader) {
		resourceService.getApiClient().addDefaultHeader(HttpHeaders.AUTHORIZATION, authHeader);
		return resourceService;
	}

	public TaxonomyServicesApi addTaxonomyHeader(TaxonomyServicesApi taxonomyServices, String authHeader) {
		taxonomyServices.getApiClient().addDefaultHeader(HttpHeaders.AUTHORIZATION, authHeader);
		return taxonomyServices;
	}

	public TaxonomyTreeServicesApi addTaxonomyTreeHeader(TaxonomyTreeServicesApi treeServicesApi, String authHeader) {
		treeServicesApi.getApiClient().addDefaultHeader(HttpHeaders.AUTHORIZATION, authHeader);
		return treeServicesApi;
	}

	public TaxonomyPermissionServiceApi addTaxonomyPermissionHeader(TaxonomyPermissionServiceApi permissionServiceApi,
			String authHeader) {
		permissionServiceApi.getApiClient().addDefaultHeader(HttpHeaders.AUTHORIZATION, authHeader);
		return permissionServiceApi;
	}

	public CommonNameServicesApi addCommonNameHeader(CommonNameServicesApi commonNameService, String authHeader) {
		commonNameService.getApiClient().addDefaultHeader(HttpHeaders.AUTHORIZATION, authHeader);
		return commonNameService;
	}

	public ObservationServiceApi addObservationHeader(ObservationServiceApi observationService, String authHeader) {
		observationService.getApiClient().addDefaultHeader(HttpHeaders.AUTHORIZATION, authHeader);
		return observationService;
	}

	public ActivityServiceApi addActivityHeader(ActivityServiceApi activityService, String authHeaders) {
		activityService.getApiClient().addDefaultHeader(HttpHeaders.AUTHORIZATION, authHeaders);
		return activityService;
	}

	public DataTableServiceApi addDataTableHeader(DataTableServiceApi dataTableService, String authHeader) {
		dataTableService.getApiClient().addDefaultHeader(HttpHeaders.AUTHORIZATION, authHeader);
		return dataTableService;
	}

	public UserServiceApi addUserHeader(UserServiceApi userService, String authHeader) {
		userService.getApiClient().addDefaultHeader(HttpHeaders.AUTHORIZATION, authHeader);
		return userService;
	}

	public UtilityServiceApi addUtilityHeaders(UtilityServiceApi utilityServices, String authHeader) {
		utilityServices.getApiClient().addDefaultHeader(HttpHeaders.AUTHORIZATION, authHeader);
		return utilityServices;
	}

}
